package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import java.io.File
import java.util.Locale
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.data.SavedMediaEntry
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.domain.MediaKind
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SelectedMedia(
    val boardId: String,
    val items: List<ThreadMediaItem>,
    val initialIndex: Int,
    val threadNumber: Int,
    val threadTitle: String
)

internal data class MediaSourceReference(
    val boardId: String,
    val threadNumber: Int,
    val threadTitle: String,
    val postNumber: Int,
    val timestamp: Long,
    val priority: Int,
    val sourceLabel: String = ""
) {
    val id: String get() = "$boardId/$threadNumber/$postNumber"
}

internal data class CachedMediaRow(
    val id: String,
    val path: String,
    val boardId: String,
    val threadNumber: Int,
    val threadTitle: String,
    val postNumber: Int,
    val name: String,
    val sizeKb: Int,
    val kind: MediaKind,
    val timestamp: Long,
    val sources: List<MediaSourceReference> = emptyList(),
    val localFilePath: String? = null
) {
    val primarySource: MediaSourceReference
        get() = sources.minWithOrNull(compareBy<MediaSourceReference> { it.priority }
            .thenByDescending { it.timestamp })
            ?: MediaSourceReference(boardId, threadNumber, threadTitle, postNumber, timestamp, Int.MAX_VALUE)
}

internal var lastMediaReconcileAt = 0L

internal fun mergeMediaRows(rows: List<CachedMediaRow>): List<CachedMediaRow> =
    rows.groupBy { it.id }.values.map { duplicates ->
        val sources = duplicates.flatMap { it.sources }.distinctBy { it.id }
            .sortedWith(compareBy<MediaSourceReference> { it.priority }.thenByDescending { it.timestamp })
        val preferred = duplicates.minWithOrNull(
            compareBy<CachedMediaRow> { it.primarySource.priority }
                .thenByDescending { it.timestamp }
        ) ?: duplicates.first()
        preferred.copy(sources = sources)
    }

internal data class MediaLibraryDetails(
    val name: String,
    val kind: MediaKind,
    val sizeKb: Int,
    val localCopyDescription: String,
    val sources: List<MediaSourceReference>
)

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaLibraryScreen(
    store: SavedMediaStore,
    threadLibraryStore: ThreadLibraryStore,
    threadRepository: ThreadRepository,
    mediaRepository: MediaRepository,
    archiveStore: OfflineArchiveStore,
    onOpenPost: (String, Int, Int, String) -> Unit
) {
    val context = LocalContext.current
    val settingsPrefs = remember { SecurePrefs.open(context, "media-library-settings") }
    val appSettings = remember { SecurePrefs.open(context, "app-settings") }
    var privacyRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(appSettings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "paranoia") privacyRevision++
        }
        appSettings.registerOnSharedPreferenceChangeListener(listener)
        onDispose { appSettings.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val paranoia = remember(privacyRevision) { appSettings.getBoolean("paranoia", false) }
    var settingsRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(settingsPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settingsRevision++ }
        settingsPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settingsPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val visibleSections = buildList {
        if (settingsPrefs.getBoolean("mediaLibraryShowSaved", true)) add("saved")
        if (settingsPrefs.getBoolean("mediaLibraryShowDownloadedThreads", true)) add("downloaded")
        if (settingsPrefs.getBoolean("mediaLibraryShowCache", true)) add("cache")
    }.ifEmpty { listOf("saved") }
    val rememberLastSection = settingsPrefs.getBoolean("mediaLibraryRememberLastSection", true)
    val defaultSection = settingsPrefs.getString("mediaLibraryDefaultSection", "saved") ?: "saved"
    val gridSize = settingsPrefs.getFloat("mediaLibraryGridSize", 112f).coerceIn(88f, 160f)
    val showFileNames = settingsPrefs.getBoolean("mediaLibraryShowFileNames", true)
    val showSourceInfo = settingsPrefs.getBoolean("mediaLibraryShowSourceInfo", true)
    val saved by store.entries.collectAsStateWithLifecycle()
    val archives by archiveStore.entries.collectAsStateWithLifecycle()
    val library by threadLibraryStore.state.collectAsStateWithLifecycle()
    var section by rememberSaveable {
        mutableStateOf(
            (if (rememberLastSection) settingsPrefs.getString("mediaLibraryLastSection", defaultSection) else defaultSection)
                ?.takeIf { it in visibleSections } ?: visibleSections.first()
        )
    }
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var selectedBoard by rememberSaveable { mutableStateOf("") }
    var boardFilterExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(settingsPrefs.getString("mediaLibraryDefaultSort", "newest") ?: "newest") }
    var appliedDefaultSort by remember { mutableStateOf(settingsPrefs.getString("mediaLibraryDefaultSort", "newest") ?: "newest") }
    var cachedMedia by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }
    var archivedMedia by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }
    var cacheScanning by remember { mutableStateOf(false) }
    var archiveScanning by remember { mutableStateOf(false) }
    var cacheRefresh by rememberSaveable { mutableIntStateOf(0) }
    var archiveRefresh by rememberSaveable { mutableIntStateOf(0) }
    val favoritePreferences = remember { SecurePrefs.open(context, "media-library") }
    var favoriteIds by remember { mutableStateOf(favoritePreferences.getStringSet("favorites", mutableSetOf())?.toSet() ?: emptySet()) }
    var selectedMedia by remember { mutableStateOf<SelectedMedia?>(null) }
    var selectedDetails by remember { mutableStateOf<MediaLibraryDetails?>(null) }
    var pendingRemoval by remember { mutableStateOf<SavedMediaEntry?>(null) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedSavedIds by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var bulkMoveDialog by remember { mutableStateOf(false) }
    var bulkDeleteDialog by remember { mutableStateOf(false) }
    val savedFolders by store.folders.collectAsStateWithLifecycle()
    var folderFilter by rememberSaveable { mutableStateOf("all") }
    var folderDialog by remember { mutableStateOf<String?>(null) }
    var folderName by remember { mutableStateOf("") }
    var editingFolderId by remember { mutableStateOf<String?>(null) }
    var movingEntry by remember { mutableStateOf<SavedMediaEntry?>(null) }
    var folderMenuExpanded by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val savedGridState = rememberLazyGridState()
    val archiveGridState = rememberLazyGridState()
    val cacheGridState = rememberLazyGridState()

     LaunchedEffect(settingsRevision) {
        val allowed = buildList {
            if (settingsPrefs.getBoolean("mediaLibraryShowSaved", true)) add("saved")
            if (settingsPrefs.getBoolean("mediaLibraryShowDownloadedThreads", true)) add("downloaded")
            if (settingsPrefs.getBoolean("mediaLibraryShowCache", true)) add("cache")
        }.ifEmpty { listOf("saved") }
        if (section !in allowed) {
            val preferred = if (rememberLastSection) {
                settingsPrefs.getString("mediaLibraryLastSection", defaultSection)
            } else defaultSection
            section = preferred?.takeIf { it in allowed } ?: allowed.first()
        }
        val currentDefaultSort = settingsPrefs.getString("mediaLibraryDefaultSort", "newest") ?: "newest"
        if (currentDefaultSort != appliedDefaultSort) {
            appliedDefaultSort = currentDefaultSort
            sort = currentDefaultSort
        }
    }
    LaunchedEffect(section, rememberLastSection) {
        selectionMode = false
        selectedSavedIds = emptySet()
        query = ""
        filter = "all"
        selectedBoard = ""
        if (rememberLastSection) settingsPrefs.edit().putString("mediaLibraryLastSection", section).apply()
    }
    LaunchedEffect(Unit) {
        // Not on every tab visit: reconcile stats every file and holds the store mutex.
        val now = System.currentTimeMillis()
        if (now - lastMediaReconcileAt > 60_000L) {
            lastMediaReconcileAt = now
            withContext(Dispatchers.IO) {
                store.reconcile()
                archiveStore.reconcile()
            }
        }
    }
    // Key on thread identities, not on list objects: bookmark/history metadata updates (new-reply counters,
    // activity checks) replace the lists while a scan is running and used to restart it forever.
    val archiveScanKeys = remember(archives) { archives.map { "${it.boardId}/${it.threadNumber}" } }
    val scanKeys = remember(archives, library.bookmarks, library.history) {
        (archives.map { "${it.boardId}/${it.threadNumber}" } + library.bookmarks.map { "${it.boardId}/${it.number}" } +
            library.history.map { "${it.boardId}/${it.number}" }).distinct()
    }
    LaunchedEffect(archiveScanKeys, archiveRefresh, section) {
        if (section != "downloaded") {
            archivedMedia = emptyList()
            archiveScanning = false
            return@LaunchedEffect
        }
        archiveScanning = true
        try {
            archivedMedia = scanArchivedMedia(archives, archiveStore, mediaRepository)
        } finally {
            if (currentCoroutineContext().isActive) archiveScanning = false
        }
    }

    LaunchedEffect(scanKeys, cacheRefresh, section) {
        if (section != "cache") {
            cachedMedia = emptyList()
            cacheScanning = false
            return@LaunchedEffect
        }
        cacheScanning = true
        try {
            cachedMedia = scanCachedMedia(
                archives, library.bookmarks, library.history,
                threadRepository, archiveStore, mediaRepository
            ) { partial -> cachedMedia = partial }
        } finally {
            if (currentCoroutineContext().isActive) cacheScanning = false
        }
    }

    fun toggleFavorite(id: String) {
        val updated = if (id in favoriteIds) favoriteIds - id else favoriteIds + id
        favoriteIds = updated
        favoritePreferences.edit().putStringSet("favorites", updated).apply()
    }
    var visibleSaved by remember { mutableStateOf<List<SavedMediaEntry>>(emptyList()) }
    var visibleArchived by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }
    var visibleCache by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }

    LaunchedEffect(section, saved, archivedMedia, cachedMedia, query, filter, sort, favoriteIds, selectedBoard, folderFilter) {
        val sectionSnapshot = section
        val querySnapshot = query
        val filterSnapshot = filter
        val sortSnapshot = sort
        val favoriteSnapshot = favoriteIds
        val boardSnapshot = selectedBoard
        val folderFilterSnapshot = folderFilter
        // Search is intentionally debounced; section changes and data updates still apply immediately.
        if (querySnapshot.isNotBlank()) delay(120)
        val result = withContext(Dispatchers.Default) {
            fun matchesType(kind: MediaKind, id: String, name: String): Boolean {
                val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                return when (filterSnapshot) {
                    "images" -> kind == MediaKind.IMAGE || kind == MediaKind.GIF
                    "video" -> MediaGalleryFilterPolicy.isVideoLike(kind, extension)
                    "audio" -> MediaGalleryFilterPolicy.isAudioLike(kind, extension)
                    "other" -> kind == MediaKind.OTHER
                    "favorites" -> id in favoriteSnapshot
                    else -> true
                }
            }
            val savedResult = if (sectionSnapshot == "saved") saved.filter { item ->
                (folderFilterSnapshot == "all" || (item.folderId ?: "root") == folderFilterSnapshot) &&
                (boardSnapshot.isBlank() || item.boardId == boardSnapshot) &&
                    (querySnapshot.isBlank() || item.name.contains(querySnapshot, true) ||
                        item.boardId.contains(querySnapshot, true) || item.threadTitle.contains(querySnapshot, true) ||
                        item.threadNumber.toString().contains(querySnapshot) || item.postNumber.toString().contains(querySnapshot)) &&
                    matchesType(item.kind, item.id, item.name)
            }.let { values ->
                when (sortSnapshot) {
                    "oldest" -> values.sortedBy { it.savedAt }
                    "largest" -> values.sortedByDescending { it.sizeKb }
                    "name" -> values.sortedBy { it.name.lowercase() }
                    else -> values.sortedByDescending { it.savedAt }
                }
            } else emptyList()
            fun filterCached(source: List<CachedMediaRow>): List<CachedMediaRow> =
                source.filter { item ->
                    (boardSnapshot.isBlank() || item.sources.any { it.boardId == boardSnapshot }) &&
                        (querySnapshot.isBlank() || item.name.contains(querySnapshot, true) || item.sources.any { source ->
                            source.boardId.contains(querySnapshot, true) || source.threadTitle.contains(querySnapshot, true) ||
                                source.threadNumber.toString().contains(querySnapshot) || source.postNumber.toString().contains(querySnapshot)
                        }) && matchesType(item.kind, item.id, item.name)
                }.let { values ->
                    when (sortSnapshot) {
                        "oldest" -> values.sortedBy { it.timestamp }
                        "largest" -> values.sortedByDescending { it.sizeKb }
                        "name" -> values.sortedBy { it.name.lowercase() }
                        "source" -> values.sortedWith(compareBy<CachedMediaRow> { it.primarySource.priority }
                            .thenByDescending { it.timestamp }.thenBy { it.name.lowercase() })
                        else -> values.sortedByDescending { it.timestamp }
                    }
                }
            val archivedResult = if (sectionSnapshot == "downloaded") filterCached(archivedMedia) else emptyList()
            val cacheResult = if (sectionSnapshot == "cache") filterCached(cachedMedia) else emptyList()
            Triple(savedResult, archivedResult, cacheResult)
        }
        visibleSaved = result.first
        visibleArchived = result.second
        visibleCache = result.third
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Медиатека", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    Box {
                        IconButton(onClick = { boardFilterExpanded = true }) {
                            Icon(
                                androidx.compose.material.icons.Icons.Filled.FilterList,
                                contentDescription = "Фильтры"
                            )
                        }
                        ModernDropdownMenu(
                            expanded = boardFilterExpanded,
                            onDismissRequest = { boardFilterExpanded = false }
                        ) {
                            listOf(
                                "all" to "Все типы",
                                "images" to "Фото",
                                "video" to "Видео",
                                "audio" to "Аудио",
                                "other" to "Другие",
                                "favorites" to "Избранное"
                            ).forEach { (key, title) ->
                                ModernDropdownMenuItem(
                                    text = { Text(if (filter == key) "✓ $title" else title) },
                                    onClick = { filter = key; boardFilterExpanded = false }
                                )
                            }
                            HorizontalDivider()
                            ModernDropdownMenuItem(
                                text = { Text(if (selectedBoard.isBlank()) "✓ Все доски" else "Все доски") },
                                onClick = { selectedBoard = ""; boardFilterExpanded = false }
                            )
                            val boardIDs = when (section) {
                                "saved" -> saved.map { it.boardId }
                                "downloaded" -> archivedMedia.map { it.boardId }
                                else -> cachedMedia.map { it.boardId }
                            }.distinct().sorted()
                            boardIDs.forEach { boardID ->
                                ModernDropdownMenuItem(
                                    text = { Text(if (selectedBoard == boardID) "✓ /$boardID/" else "/$boardID/") },
                                    onClick = { selectedBoard = boardID; boardFilterExpanded = false }
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) query = ""
                    }) {
                        Icon(
                            if (searchExpanded) androidx.compose.material.icons.Icons.Filled.Close
                            else androidx.compose.material.icons.Icons.Filled.Search,
                            contentDescription = if (searchExpanded) "Закрыть поиск" else "Поиск"
                        )
                    }
                    Box {
                        IconButton(onClick = { sortMenuExpanded = true }) {
                            Icon(
                                androidx.compose.material.icons.Icons.Filled.Sort,
                                contentDescription = "Сортировка"
                            )
                        }
                        ModernDropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            listOf(
                                "newest" to "Сначала новые",
                                "oldest" to "Сначала старые",
                                "largest" to "Сначала большие",
                                "name" to "По имени",
                                "source" to "По источнику"
                            ).forEach { (key, title) ->
                                ModernDropdownMenuItem(
                                    text = { Text(if (sort == key) "✓ $title" else title) },
                                    onClick = {
                                        sort = key
                                        settingsPrefs.edit().putString("mediaLibraryDefaultSort", key).apply()
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    if (section == "saved") {
                        TextButton(onClick = {
                            selectionMode = !selectionMode
                            selectedSavedIds = emptySet()
                        }) { Text(if (selectionMode) "Готово" else "Выбрать") }
                        Box {
                            IconButton(onClick = { folderMenuExpanded = true }) {
                                Icon(androidx.compose.material.icons.Icons.Filled.Folder, contentDescription = "Папки")
                            }
                            ModernDropdownMenu(expanded = folderMenuExpanded, onDismissRequest = { folderMenuExpanded = false }) {
                                ModernDropdownMenuItem(text = { Text(if (folderFilter == "all") "✓ Все файлы" else "Все файлы") }, onClick = {
                                    folderFilter = "all"; folderMenuExpanded = false
                                })
                                ModernDropdownMenuItem(text = { Text(if (folderFilter == "root") "✓ Без папки" else "Без папки") }, onClick = {
                                    folderFilter = "root"; folderMenuExpanded = false
                                })
                                savedFolders.forEach { folder ->
                                    ModernDropdownMenuItem(text = { Text(if (folderFilter == folder.id) "✓ ${folder.name}" else folder.name) }, onClick = {
                                        folderFilter = folder.id; folderMenuExpanded = false
                                    })
                                }
                                HorizontalDivider()
                                ModernDropdownMenuItem(text = { Text("Создать папку") }, onClick = {
                                    folderName = ""; editingFolderId = null; folderError = null
                                    folderDialog = "create"; folderMenuExpanded = false
                                })
                                savedFolders.firstOrNull { it.id == folderFilter }?.let { selectedFolder ->
                                    ModernDropdownMenuItem(text = { Text("Переименовать папку") }, onClick = {
                                        folderName = selectedFolder.name; editingFolderId = selectedFolder.id
                                        folderError = null; folderDialog = "rename"; folderMenuExpanded = false
                                    })
                                    ModernDropdownMenuItem(text = { Text("Удалить папку") }, onClick = {
                                        editingFolderId = selectedFolder.id; folderDialog = "delete"; folderMenuExpanded = false
                                    })
                                }
                            }
                        }
                    }
                    if (section == "cache") {
                        IconButton(onClick = { cacheRefresh++ }, enabled = !cacheScanning) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "Обновить")
                        }
                    }
                    if (section == "downloaded") {
                        IconButton(onClick = { archiveRefresh++ }, enabled = !archiveScanning) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Refresh, contentDescription = "Обновить")
                        }
                    }
                }
            )
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (visibleSections.size > 1) {
                SingleChoiceSegmentedButtonRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    visibleSections.forEachIndexed { index, value ->
                        val title = when (value) {
                            "saved" -> "Сохранённые"
                            "downloaded" -> "Скачанные треды"
                            else -> "Кэш"
                        }
                        SegmentedButton(
                            selected = section == value,
                            onClick = { section = value },
                            shape = SegmentedButtonDefaults.itemShape(index, visibleSections.size),
                            label = { Text(title, maxLines = 1, style = MaterialTheme.typography.labelMedium, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
            if (searchExpanded) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).height(52.dp),
                    singleLine = true,
                    placeholder = { Text("Имя файла, доска или тред") },
                    trailingIcon = {
                        IconButton(onClick = { query = ""; searchExpanded = false }) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Close, contentDescription = "Закрыть поиск")
                        }
                    }
                )
            }
            when (section) {
                "saved" -> if (visibleSaved.isEmpty()) {
                    EmptyMediaState(if (saved.isEmpty()) "Пока нет сохранённых файлов. Сохраняйте вложения прямо из постов." else "Ничего не найдено.")
                } else {
                    Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(state = savedGridState, modifier = Modifier.fillMaxSize(),
                        columns = GridCells.Adaptive(minSize = gridSize.dp), contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleSaved, key = { it.id }) { item ->
                            MediaLibraryTile(
                                thumbnail = File(item.localPath),
                                kind = item.kind,
                                name = item.name,
                                showName = showFileNames,
                                showSourceInfo = showSourceInfo,
                                cardMinHeight = gridSize.dp,
                                selectionMode = selectionMode,
                                selected = item.id in selectedSavedIds,
                                onSelectionToggle = {
                                    selectionMode = true
                                    selectedSavedIds = if (item.id in selectedSavedIds) selectedSavedIds - item.id
                                        else selectedSavedIds + item.id
                                },
                                source = "${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()}",
                                onOpen = {
                                    if (selectionMode) {
                                        selectedSavedIds = if (item.id in selectedSavedIds) selectedSavedIds - item.id
                                            else selectedSavedIds + item.id
                                    } else {
                                    val viewerItems = visibleSaved.map { entry ->
                                        ThreadMediaItem(
                                            postNumber = entry.postNumber,
                                            file = MediaAttachment(
                                                path = entry.path, name = entry.name, sizeKb = entry.sizeKb,
                                                width = entry.width, height = entry.height
                                            ),
                                            sourceBoardId = entry.boardId,
                                            sourceThreadNumber = entry.threadNumber,
                                            sourceThreadTitle = entry.threadTitle,
                                            localFilePath = entry.localPath
                                        )
                                    }
                                    selectedMedia = SelectedMedia(
                                        boardId = item.boardId,
                                        items = viewerItems,
                                        initialIndex = visibleSaved.indexOfFirst { it.id == item.id }.coerceAtLeast(0),
                                        threadNumber = item.threadNumber,
                                        threadTitle = item.threadTitle
                                    )
                                    }
                                },
                                trailing = {
                                    MediaLibraryTileActions(
                                        isFavorite = item.id in favoriteIds,
                                        onToggleFavorite = { toggleFavorite(item.id) },
                                        onOpenSource = { onOpenPost(item.boardId, item.threadNumber, item.postNumber, item.threadTitle) },
                                        onDetails = {
                                            selectedDetails = MediaLibraryDetails(
                                                item.name, item.kind, item.sizeKb, "Есть · сохранённая копия",
                                                listOf(MediaSourceReference(item.boardId, item.threadNumber, item.threadTitle,
                                                    item.postNumber, item.savedAt, 1, "Сохранённая копия"))
                                            )
                                        },
                                        onDelete = { pendingRemoval = item },
                                        onMove = { movingEntry = item },
                                        onRename = {
                                            movingEntry = item
                                            folderName = item.name
                                            folderDialog = "rename-file"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    FastScrollArrows(savedGridState)
                    if (selectionMode && selectedSavedIds.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            tonalElevation = 6.dp,
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("${selectedSavedIds.size} выбрано", style = MaterialTheme.typography.labelLarge)
                                TextButton(onClick = { bulkMoveDialog = true }) { Text("В папку") }
                                TextButton(onClick = { bulkDeleteDialog = true }) { Text("Удалить") }
                            }
                        }
                    }
                    }
                }
                "downloaded" -> when {
                    archiveScanning -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator()
                            Text("Индексируем оригиналы офлайн-архивов…")
                        }
                    }
                    visibleArchived.isEmpty() -> EmptyMediaState(
                        if (archivedMedia.isEmpty()) "В сохранённых тредах пока нет доступных оригиналов вложений."
                        else "По запросу ничего не найдено."
                    )
                    else -> Box(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(state = archiveGridState, modifier = Modifier.fillMaxSize(),
                            columns = GridCells.Adaptive(minSize = gridSize.dp), contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleArchived, key = { it.id }) { item ->
                            MediaLibraryTile(
                                thumbnail = item.localFilePath?.let(::File),
                                kind = item.kind,
                                name = item.name,
                                showName = showFileNames,
                                showSourceInfo = showSourceInfo,
                                cardMinHeight = gridSize.dp,
                                source = "${item.primarySource.boardId} · тред №${item.primarySource.threadNumber} · пост №${item.primarySource.postNumber}" +
                                    if (item.sources.size > 1) " · ещё ${item.sources.size - 1}" else "",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()} · офлайн-оригинал",
                                onOpen = {
                                    val source = item.primarySource
                                    val viewerItems = visibleArchived.map { row ->
                                        val origin = row.primarySource
                                        ThreadMediaItem(
                                            postNumber = origin.postNumber,
                                            file = MediaAttachment(path = row.path, name = row.name, sizeKb = row.sizeKb),
                                            sourceBoardId = origin.boardId,
                                            sourceThreadNumber = origin.threadNumber,
                                            sourceThreadTitle = origin.threadTitle,
                                            localFilePath = row.localFilePath
                                        )
                                    }
                                    selectedMedia = SelectedMedia(
                                        boardId = source.boardId,
                                        items = viewerItems,
                                        initialIndex = viewerItems.indexOfFirst {
                                            it.file.path == item.path && it.postNumber == source.postNumber
                                        }.coerceAtLeast(0),
                                        threadNumber = source.threadNumber,
                                        threadTitle = source.threadTitle
                                    )
                                },
                                trailing = {
                                    MediaLibraryTileActions(
                                        isFavorite = item.id in favoriteIds,
                                        onToggleFavorite = { toggleFavorite(item.id) },
                                        onOpenSource = { onOpenPost(item.primarySource.boardId, item.primarySource.threadNumber, item.primarySource.postNumber, item.primarySource.threadTitle) },
                                        onDetails = {
                                            selectedDetails = MediaLibraryDetails(item.name, item.kind, item.sizeKb,
                                                "Есть · локальная копия", item.sources)
                                        },
                                        onSave = {
                                            val sourceFile = item.localFilePath?.let(::File)
                                            if (sourceFile == null) {
                                                android.widget.Toast.makeText(context, "Локальный файл недоступен", android.widget.Toast.LENGTH_SHORT).show()
                                            } else {
                                                scope.launch {
                                                    runCatching {
                                                        store.saveFromFile(
                                                            item.primarySource.boardId,
                                                            item.primarySource.threadNumber,
                                                            item.primarySource.threadTitle,
                                                            item.primarySource.postNumber,
                                                            MediaAttachment(item.path, name = item.name, sizeKb = item.sizeKb,
                                                                width = 0, height = 0),
                                                            sourceFile
                                                        )
                                                    }.onSuccess { added ->
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            if (added) "Добавлено в медиатеку" else "Файл уже есть в медиатеке",
                                                            android.widget.Toast.LENGTH_SHORT
                                                        ).show()
                                                    }.onFailure { error ->
                                                        android.widget.Toast.makeText(
                                                            context, error.localizedMessage ?: "Не удалось сохранить файл",
                                                            android.widget.Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            )
                        }
                    }
                    FastScrollArrows(archiveGridState)
                    }
                }
                "cache" -> when {
                    cacheScanning -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator()
                            Text("Проверяем локальный кэш тредов и оригиналов…")
                        }
                    }
                    visibleCache.isEmpty() -> EmptyMediaState(
                        if (cachedMedia.isEmpty()) "В кэше пока нет оригиналов из известных закладок и истории. Миниатюры не считаются оригиналами."
                        else "По запросу ничего не найдено."
                    )
                    else -> Box(Modifier.fillMaxSize()) {
                        LazyVerticalGrid(state = cacheGridState, modifier = Modifier.fillMaxSize(),
                            columns = GridCells.Adaptive(minSize = gridSize.dp), contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleCache, key = { it.id }) { item ->
                            MediaLibraryTile(
                                thumbnail = item.localFilePath?.let(::File),
                                kind = item.kind,
                                name = item.name,
                                showName = showFileNames,
                                showSourceInfo = showSourceInfo,
                                cardMinHeight = gridSize.dp,
                                source = "${item.primarySource.boardId} · тред №${item.primarySource.threadNumber} · пост №${item.primarySource.postNumber}" +
                                    if (item.sources.size > 1) " · ещё ${item.sources.size - 1}" else "",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()} · локальный оригинал",
                                onOpen = {
                                    val source = item.primarySource
                                    val viewerItems = visibleCache.map { row ->
                                        val origin = row.primarySource
                                        ThreadMediaItem(
                                            postNumber = origin.postNumber,
                                            file = MediaAttachment(path = row.path, name = row.name, sizeKb = row.sizeKb),
                                            sourceBoardId = origin.boardId,
                                            sourceThreadNumber = origin.threadNumber,
                                            sourceThreadTitle = origin.threadTitle,
                                            localFilePath = row.localFilePath
                                        )
                                    }
                                    selectedMedia = SelectedMedia(
                                        boardId = source.boardId,
                                        items = viewerItems,
                                        initialIndex = viewerItems.indexOfFirst {
                                            it.file.path == item.path && it.postNumber == source.postNumber
                                        }.coerceAtLeast(0),
                                        threadNumber = source.threadNumber,
                                        threadTitle = source.threadTitle
                                    )
                                },
                                trailing = {
                                    MediaLibraryTileActions(
                                        isFavorite = item.id in favoriteIds,
                                        onToggleFavorite = { toggleFavorite(item.id) },
                                        onOpenSource = { onOpenPost(item.primarySource.boardId, item.primarySource.threadNumber, item.primarySource.postNumber, item.primarySource.threadTitle) },
                                        onDetails = {
                                            selectedDetails = MediaLibraryDetails(item.name, item.kind, item.sizeKb,
                                                "Есть · локальная копия", item.sources)
                                        }
                                    )
                                }
                            )
                        }
                    }
                    FastScrollArrows(cacheGridState)
                    }
                }

            }
        }
    }
    folderDialog?.let { mode ->
        AlertDialog(
            onDismissRequest = { folderDialog = null; folderError = null },
            title = { Text(when (mode) {
                "create" -> "Новая папка"
                "rename" -> "Переименовать папку"
                "delete" -> "Удалить папку?"
                else -> "Переименовать файл"
            }) },
            text = {
                when (mode) {
                    "create", "rename", "rename-file" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = folderName, onValueChange = { folderName = it },
                            singleLine = true, label = { Text(if (mode == "rename-file") "Имя файла" else "Название папки") }
                        )
                        folderError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                    "delete" -> Text("Файлы останутся в медиатеке и будут перемещены в раздел «Без папки».")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            when (mode) {
                                "create" -> {
                                    val created = store.createFolder(folderName)
                                    folderFilter = created.id
                                }
                                "rename" -> editingFolderId?.let { store.renameFolder(it, folderName) }
                                "delete" -> editingFolderId?.let { store.deleteFolder(it); folderFilter = "all" }
                                "rename-file" -> movingEntry?.let { store.renameEntry(it.id, folderName) }
                            }
                            folderDialog = null; folderError = null
                        } catch (error: Exception) {
                            folderError = error.message ?: "Не удалось выполнить операцию"
                        }
                    }
                }) { Text(if (mode == "delete") "Удалить папку" else "Сохранить") }
            },
            dismissButton = { TextButton(onClick = { folderDialog = null; folderError = null }) { Text("Отмена") } }
        )
    }
    if (bulkMoveDialog) {
        AlertDialog(
            onDismissRequest = { bulkMoveDialog = false },
            title = { Text("Переместить файлы (${selectedSavedIds.size})") },
            text = {
                Column {
                    TextButton(onClick = {
                        scope.launch { store.moveToFolder(selectedSavedIds, null) }
                        bulkMoveDialog = false
                        selectedSavedIds = emptySet()
                        selectionMode = false
                    }) { Text("Без папки") }
                    savedFolders.forEach { folder ->
                        TextButton(onClick = {
                            scope.launch { store.moveToFolder(selectedSavedIds, folder.id) }
                            bulkMoveDialog = false
                            selectedSavedIds = emptySet()
                            selectionMode = false
                        }) { Text(folder.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bulkMoveDialog = false }) { Text("Отмена") } }
        )
    }
    if (bulkDeleteDialog) {
        AlertDialog(
            onDismissRequest = { bulkDeleteDialog = false },
            title = { Text("Удалить файлы?") },
            text = { Text("${selectedSavedIds.size} файлов будут удалены из медиатеки и локального хранилища.") },
            confirmButton = {
                TextButton(onClick = {
                    val entries = saved.filter { it.id in selectedSavedIds }
                    bulkDeleteDialog = false
                    selectedSavedIds = emptySet()
                    selectionMode = false
                    scope.launch { entries.forEach { store.remove(it) } }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { bulkDeleteDialog = false }) { Text("Отмена") } }
        )
    }
    movingEntry?.let { item ->
        AlertDialog(
            onDismissRequest = { movingEntry = null },
            title = { Text("Переместить в папку") },
            text = {
                Column {
                    TextButton(onClick = {
                        scope.launch { store.moveToFolder(setOf(item.id), null) }
                        movingEntry = null
                    }) { Text("Без папки") }
                    savedFolders.forEach { folder ->
                        TextButton(onClick = {
                            scope.launch { store.moveToFolder(setOf(item.id), folder.id) }
                            movingEntry = null
                        }) { Text(folder.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { movingEntry = null }) { Text("Готово") } }
        )
    }
    pendingRemoval?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Удалить файл?") },
            text = { Text(item.name + " будет удалён из медиатеки и локального хранилища.") },
            confirmButton = {
                TextButton(onClick = {
                    val selected = item
                    pendingRemoval = null
                    scope.launch { store.remove(selected) }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Отмена") } }
        )
    }
    selectedDetails?.let { details ->
        ModalBottomSheet(onDismissRequest = { selectedDetails = null }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(details.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "${details.kind.name.lowercase()} · ${details.sizeKb} КБ · ${details.localCopyDescription}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("Исходные посты · ${details.sources.size}", style = MaterialTheme.typography.titleMedium)
                details.sources.sortedWith(compareBy<MediaSourceReference> { it.priority }.thenByDescending { it.timestamp }).forEach { source ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("/${source.boardId}/ · тред №${source.threadNumber}", fontWeight = FontWeight.Medium)
                        if (source.threadTitle.isNotBlank()) Text(source.threadTitle, style = MaterialTheme.typography.bodySmall)
                        Text("${source.sourceLabel} · пост №${source.postNumber}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = {
                            selectedDetails = null
                            onOpenPost(source.boardId, source.threadNumber, source.postNumber, source.threadTitle)
                        }) { Text("Открыть исходный пост") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

        selectedMedia?.let { selected ->
            ThreadMediaViewer(
                items = selected.items,
                initialIndex = selected.initialIndex,
                boardId = selected.boardId,
                repository = mediaRepository,
                savedMediaStore = store,
                threadNumber = selected.threadNumber,
                threadTitle = selected.threadTitle,
                allowSave = false,
                allowPrefetch = !paranoia,
                onDismiss = { selectedMedia = null },
                onOpenMediaPost = { media ->
                    selectedMedia = null
                    onOpenPost(
                        media.sourceBoardId ?: selected.boardId,
                        media.sourceThreadNumber ?: selected.threadNumber,
                        media.postNumber,
                        media.sourceThreadTitle ?: selected.threadTitle
                    )
                }
            )
        }
}
