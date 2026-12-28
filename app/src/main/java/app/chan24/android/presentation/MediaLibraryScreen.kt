package app.chan24.android.presentation

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SelectedMedia(
    val boardId: String,
    val items: List<ThreadMediaItem>,
    val initialIndex: Int,
    val threadNumber: Int,
    val threadTitle: String
)

private data class MediaSourceReference(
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

private data class CachedMediaRow(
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

private var lastMediaReconcileAt = 0L

private fun mergeMediaRows(rows: List<CachedMediaRow>): List<CachedMediaRow> =
    rows.groupBy { it.id }.values.map { duplicates ->
        val sources = duplicates.flatMap { it.sources }.distinctBy { it.id }
            .sortedWith(compareBy<MediaSourceReference> { it.priority }.thenByDescending { it.timestamp })
        val preferred = duplicates.minWithOrNull(
            compareBy<CachedMediaRow> { it.primarySource.priority }
                .thenByDescending { it.timestamp }
        ) ?: duplicates.first()
        preferred.copy(sources = sources)
    }

private data class MediaLibraryDetails(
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
    val settingsPrefs = remember { context.getSharedPreferences("media-library-settings", android.content.Context.MODE_PRIVATE) }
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
    val favoritePreferences = remember { context.getSharedPreferences("media-library", android.content.Context.MODE_PRIVATE) }
    var favoriteIds by remember { mutableStateOf(favoritePreferences.getStringSet("favorites", mutableSetOf())?.toSet() ?: emptySet()) }
    var selectedMedia by remember { mutableStateOf<SelectedMedia?>(null) }
    var selectedDetails by remember { mutableStateOf<MediaLibraryDetails?>(null) }
    var pendingRemoval by remember { mutableStateOf<SavedMediaEntry?>(null) }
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
            val indexed = mutableListOf<CachedMediaRow>()
            for (batch in archives.chunked(3)) {
                val results = coroutineScope {
                    batch.map { entry ->
                        async(Dispatchers.IO) {
                            val snapshot = archiveStore.readThread(entry.boardId, entry.threadNumber)
                                ?: return@async emptyList()
                            snapshot.posts.flatMap { post ->
                                post.files.mapNotNull { file ->
                                    if (!MediaLibraryStoragePolicy.includesDownloadedMedia(file.kind)) return@mapNotNull null
                                    val localFile = archiveStore.localMediaFile(entry.boardId, file.path)
                                        ?: return@mapNotNull null
                                    CachedMediaRow(
                                        id = mediaRepository.resolveMediaUrl(entry.boardId, file.path) ?: "${entry.boardId}/${file.path}",
                                        path = file.path, boardId = entry.boardId, threadNumber = entry.threadNumber,
                                        threadTitle = entry.title, postNumber = post.number,
                                        name = file.name, sizeKb = file.sizeKb, kind = file.kind,
                                        timestamp = post.timestamp,
                                        sources = listOf(MediaSourceReference(entry.boardId, entry.threadNumber, entry.title, post.number, post.timestamp, 0, "Офлайн")),
                                        localFilePath = localFile.absolutePath
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                results.forEach(indexed::addAll)
            }
            archivedMedia = withContext(Dispatchers.Default) {
                mergeMediaRows(indexed).sortedWith(
                    compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
                )
            }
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
            val archiveKeys = archives.mapTo(hashSetOf()) { "${it.boardId}/${it.threadNumber}" }
            val bookmarkKeys = library.bookmarks.mapTo(hashSetOf()) { "${it.boardId}/${it.number}" }
            val threads = (archives.map { Triple(it.boardId, it.threadNumber, it.title) } +
                library.bookmarks.map { Triple(it.boardId, it.number, it.title) } +
                library.history.map { Triple(it.boardId, it.number, it.title) })
                .distinctBy { "${it.first}/${it.second}" }
            val indexed = mutableListOf<CachedMediaRow>()
            var lastPublish = System.currentTimeMillis()
            for (batch in threads.chunked(3)) {
                val results = coroutineScope {
                    batch.map { (board, number, title) ->
                        async(Dispatchers.IO) {
                            val snapshot = threadRepository.cachedThread(board, number) ?: return@async emptyList()
                            snapshot.posts.flatMap { post ->
                                post.files.mapNotNull { file ->
                                    val hasOriginalCache = mediaRepository.isOriginalCached(board, file.path)
                                    val hasOfflineArchive = archiveStore.localMediaFile(board, file.path) != null
                                    if (!MediaLibraryStoragePolicy.includesCachedMedia(
                                            kind = file.kind,
                                            hasOriginalCache = hasOriginalCache,
                                            hasOfflineArchive = hasOfflineArchive
                                        )) return@mapNotNull null
                                    val localFile = mediaRepository.localOriginalFile(board, file.path)
                                    CachedMediaRow(
                                        id = mediaRepository.resolveMediaUrl(board, file.path) ?: "${board}/${file.path}",
                                        path = file.path,
                                        boardId = board,
                                        threadNumber = number,
                                        threadTitle = title,
                                        postNumber = post.number,
                                        name = file.name,
                                        sizeKb = file.sizeKb,
                                        kind = file.kind,
                                        timestamp = post.timestamp,
                                        sources = listOf(MediaSourceReference(
                                            board, number, title, post.number, post.timestamp,
                                            when {
                                                "${board}/${number}" in archiveKeys -> 0
                                                "${board}/${number}" in bookmarkKeys -> 1
                                                else -> 3
                                            },
                                            when {
                                                "${board}/${number}" in archiveKeys -> "Офлайн"
                                                "${board}/${number}" in bookmarkKeys -> "Закладки"
                                                else -> "История"
                                            }
                                        )),
                                        localFilePath = localFile?.absolutePath
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                results.forEach(indexed::addAll)
                val tick = System.currentTimeMillis()
                if (indexed.isNotEmpty() && tick - lastPublish > 1500L) {
                    lastPublish = tick
                    val partial = indexed.toList()
                    cachedMedia = withContext(Dispatchers.Default) {
                        mergeMediaRows(partial).sortedByDescending { it.timestamp }
                    }
                }
            }
            cachedMedia = withContext(Dispatchers.Default) {
                mergeMediaRows(indexed).sortedWith(
                    compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
                )
            }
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

    LaunchedEffect(saved, archivedMedia, cachedMedia, query, filter, sort, favoriteIds, selectedBoard) {
        val querySnapshot = query
        val filterSnapshot = filter
        val sortSnapshot = sort
        val favoriteSnapshot = favoriteIds
        val boardSnapshot = selectedBoard
        val result = withContext(Dispatchers.Default) {
            fun matchesType(kind: MediaKind, id: String): Boolean = when (filterSnapshot) {
                "images" -> kind == MediaKind.IMAGE || kind == MediaKind.GIF
                "video" -> kind == MediaKind.VIDEO || kind == MediaKind.VLC
                "audio" -> kind == MediaKind.AUDIO
                "other" -> kind == MediaKind.OTHER
                "favorites" -> id in favoriteSnapshot
                else -> true
            }
            val savedResult = saved.filter { item ->
                (boardSnapshot.isBlank() || item.boardId == boardSnapshot) &&
                    (querySnapshot.isBlank() || item.name.contains(querySnapshot, true) ||
                        item.boardId.contains(querySnapshot, true) || item.threadTitle.contains(querySnapshot, true) ||
                        item.threadNumber.toString().contains(querySnapshot) || item.postNumber.toString().contains(querySnapshot)) &&
                    matchesType(item.kind, item.id)
            }.let { values ->
                when (sortSnapshot) {
                    "oldest" -> values.sortedBy { it.savedAt }
                    "largest" -> values.sortedByDescending { it.sizeKb }
                    "name" -> values.sortedBy { it.name.lowercase() }
                    else -> values.sortedByDescending { it.savedAt }
                }
            }
            fun filterCached(source: List<CachedMediaRow>): List<CachedMediaRow> =
                source.filter { item ->
                    (boardSnapshot.isBlank() || item.sources.any { it.boardId == boardSnapshot }) &&
                        (querySnapshot.isBlank() || item.name.contains(querySnapshot, true) || item.sources.any { source ->
                            source.boardId.contains(querySnapshot, true) || source.threadTitle.contains(querySnapshot, true) ||
                                source.threadNumber.toString().contains(querySnapshot) || source.postNumber.toString().contains(querySnapshot)
                        }) && matchesType(item.kind, item.id)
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
            Triple(savedResult, filterCached(archivedMedia), filterCached(cachedMedia))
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                        Spacer(Modifier.width(if (section == "saved") 48.dp else 96.dp))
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
                                source = "${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()}",
                                onOpen = {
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
                                        onDelete = { pendingRemoval = item }
                                    )
                                }
                            )
                        }
                    }
                    FastScrollArrows(savedGridState)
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
                                    val viewerItems = visibleArchived.mapNotNull { row ->
                                        val origin = row.sources.firstOrNull {
                                            it.boardId == source.boardId && it.threadNumber == source.threadNumber
                                        } ?: return@mapNotNull null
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
                                    val viewerItems = visibleCache.mapNotNull { row ->
                                        val origin = row.sources.firstOrNull {
                                            it.boardId == source.boardId && it.threadNumber == source.threadNumber
                                        } ?: return@mapNotNull null
                                        ThreadMediaItem(
                                            postNumber = origin.postNumber,
                                            file = MediaAttachment(path = row.path, name = row.name, sizeKb = row.sizeKb),
                                            sourceBoardId = origin.boardId,
                                            sourceThreadNumber = origin.threadNumber,
                                            sourceThreadTitle = origin.threadTitle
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

@Composable
private fun MediaLibraryTileActions(
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenSource: () -> Unit,
    onDetails: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(32.dp)) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.MoreVert,
                contentDescription = "Действия с файлом"
            )
        }
        ModernDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ModernDropdownMenuItem(text = { Text("Открыть исходный пост") }, onClick = {
                expanded = false
                onOpenSource()
            })
            ModernDropdownMenuItem(text = { Text(if (isFavorite) "Убрать из избранного" else "В избранное") }, onClick = {
                expanded = false
                onToggleFavorite()
            })
            ModernDropdownMenuItem(text = { Text("Сведения") }, onClick = {
                expanded = false
                onDetails()
            })
            onDelete?.let { delete ->
                ModernDropdownMenuItem(text = { Text("Удалить") }, onClick = {
                    expanded = false
                    delete()
                })
            }
        }
    }
}

@Composable
private fun MediaLibraryTile(
    thumbnail: File?,
    kind: MediaKind,
    name: String,
    showName: Boolean = true,
    showSourceInfo: Boolean = true,
    cardMinHeight: androidx.compose.ui.unit.Dp = 0.dp,
    source: String,
    details: String,
    onOpen: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    val isVideo = kind == MediaKind.VIDEO || kind == MediaKind.VLC
    val videoPoster = rememberVideoPoster(thumbnail.takeIf { isVideo })
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier.fillMaxWidth().height(cardMinHeight.coerceAtLeast(88.dp))
                    .padding(bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isVideo && videoPoster != null) {
                    Image(
                        bitmap = videoPoster,
                        contentDescription = name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        Modifier.size(38.dp).background(Color.Black.copy(alpha = 0.62f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Видео", tint = Color.White)
                    }
                } else if (thumbnail != null && kind in setOf(MediaKind.IMAGE, MediaKind.GIF)) {
                    AsyncImage(
                        model = thumbnail,
                        contentDescription = name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(
                        when (kind) {
                            MediaKind.IMAGE -> "IMAGE"
                            MediaKind.GIF -> "GIF"
                            MediaKind.VIDEO, MediaKind.VLC -> "VIDEO"
                            MediaKind.AUDIO -> "AUDIO"
                            else -> "FILE"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (showName) Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (showSourceInfo) Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            trailing?.invoke()
        }
    }
}

@Composable
private fun rememberVideoPoster(file: File?): androidx.compose.ui.graphics.ImageBitmap? {
    val path = file?.takeIf { it.isFile }?.absolutePath
    val poster by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, key1 = path) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
                } else {
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                frame?.let { bitmap ->
                    val maxDimension = maxOf(bitmap.width, bitmap.height)
                    val scaled = if (maxDimension > 720) {
                        val scale = 720f / maxDimension
                        Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                            (bitmap.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== bitmap) bitmap.recycle() }
                    } else bitmap
                    scaled.asImageBitmap()
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
    return poster
}

@Composable
private fun EmptyMediaState(message: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


