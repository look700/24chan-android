package app.chan24.android.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.data.OfflineArchiveEntry
import app.chan24.android.data.SavedMediaEntry
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.domain.MediaKind
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
    val timestamp: Long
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
    downloadManager: OfflineDownloadManager,
    onOpenThread: (String, Int, String) -> Unit
) {
    val saved by store.entries.collectAsStateWithLifecycle()
    val archives by archiveStore.entries.collectAsStateWithLifecycle()
    val jobs by downloadManager.jobs.collectAsStateWithLifecycle()
    val library by threadLibraryStore.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf("saved") }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableStateOf("newest") }
    var cachedMedia by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }
    var archivedMedia by remember { mutableStateOf<List<CachedMediaRow>>(emptyList()) }
    var cacheScanning by remember { mutableStateOf(false) }
    var archiveScanning by remember { mutableStateOf(false) }
    var cacheRefresh by rememberSaveable { mutableIntStateOf(0) }
    var archiveRefresh by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val favoritePreferences = remember { context.getSharedPreferences("media-library", android.content.Context.MODE_PRIVATE) }
    var favoriteIds by remember { mutableStateOf(favoritePreferences.getStringSet("favorites", mutableSetOf())?.toSet() ?: emptySet()) }
    var selectedMedia by remember { mutableStateOf<Pair<String, ThreadMediaItem>?>(null) }
    var pendingRemoval by remember { mutableStateOf<SavedMediaEntry?>(null) }
    var pendingArchiveRemoval by remember { mutableStateOf<OfflineArchiveEntry?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        store.reconcile()
        archiveStore.reconcile()
    }
    LaunchedEffect(archives, archiveRefresh) {
        archiveScanning = true
        try {
            val indexed = mutableListOf<CachedMediaRow>()
            for (batch in archives.chunked(3)) {
                val results = coroutineScope {
                    batch.map { entry ->
                        async {
                            val snapshot = archiveStore.readThread(entry.boardId, entry.threadNumber)
                                ?: return@async emptyList()
                            snapshot.posts.flatMap { post ->
                                post.files.mapNotNull { file ->
                                    if (!archiveStore.hasMedia(entry.boardId, file.path)) return@mapNotNull null
                                    CachedMediaRow(
                                        id = "${entry.boardId}/${entry.threadNumber}/${post.number}/${file.path}",
                                        path = file.path, boardId = entry.boardId, threadNumber = entry.threadNumber,
                                        threadTitle = entry.title, postNumber = post.number,
                                        name = file.name, sizeKb = file.sizeKb, kind = file.kind,
                                        timestamp = post.timestamp
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                results.forEach(indexed::addAll)
            }
            archivedMedia = indexed.distinctBy { it.id }.sortedWith(
                compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
            )
        } finally {
            archiveScanning = false
        }
    }

    LaunchedEffect(library.bookmarks, library.history, cacheRefresh) {
        cacheScanning = true
        try {
            val threads = (library.bookmarks.map { Triple(it.boardId, it.number, it.title) } +
                library.history.map { Triple(it.boardId, it.number, it.title) })
                .distinctBy { "${it.first}/${it.second}" }
            val indexed = mutableListOf<CachedMediaRow>()
            for (batch in threads.chunked(3)) {
                val results = coroutineScope {
                    batch.map { (board, number, title) ->
                        async {
                            val snapshot = threadRepository.cachedThread(board, number) ?: return@async emptyList()
                            snapshot.posts.flatMap { post ->
                                post.files.mapNotNull { file ->
                                    if (!mediaRepository.isOriginalCached(board, file.path)) return@mapNotNull null
                                    CachedMediaRow(
                                        id = "${board}/${number}/${post.number}/${file.path}",
                                        path = file.path,
                                        boardId = board,
                                        threadNumber = number,
                                        threadTitle = title,
                                        postNumber = post.number,
                                        name = file.name,
                                        sizeKb = file.sizeKb,
                                        kind = file.kind,
                                        timestamp = post.timestamp
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                results.forEach(indexed::addAll)
            }
            cachedMedia = indexed.distinctBy { it.id }.sortedWith(
                compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
            )
        } finally {
            cacheScanning = false
        }
    }

    fun matchesType(kind: MediaKind, id: String): Boolean = when (filter) {
        "images" -> kind == MediaKind.IMAGE || kind == MediaKind.GIF
        "video" -> kind == MediaKind.VIDEO || kind == MediaKind.VLC
        "audio" -> kind == MediaKind.AUDIO
        "other" -> kind == MediaKind.OTHER
        "favorites" -> id in favoriteIds
        else -> true
    }
    fun toggleFavorite(id: String) {
        val updated = if (id in favoriteIds) favoriteIds - id else favoriteIds + id
        favoriteIds = updated
        favoritePreferences.edit().putStringSet("favorites", updated).apply()
    }
    val visibleSaved = remember(saved, query, filter, sort, favoriteIds) {
        saved.filter { item ->
            (query.isBlank() || item.name.contains(query, true) ||
                item.boardId.contains(query, true) || item.threadTitle.contains(query, true) ||
                item.postNumber.toString().contains(query)) && matchesType(item.kind, item.id)
        }.let { values ->
            when (sort) {
                "oldest" -> values.sortedBy { it.savedAt }
                "largest" -> values.sortedByDescending { it.sizeKb }
                "name" -> values.sortedBy { it.name.lowercase() }
                "source" -> values.sortedWith(compareBy<SavedMediaEntry> { it.boardId }.thenBy { it.threadNumber })
                else -> values.sortedByDescending { it.savedAt }
            }
        }
    }
    val visibleArchived = remember(archivedMedia, query, filter, sort, favoriteIds) {
        archivedMedia.filter { item ->
            (query.isBlank() || item.name.contains(query, true) ||
                item.boardId.contains(query, true) || item.threadTitle.contains(query, true) ||
                item.postNumber.toString().contains(query)) && matchesType(item.kind, item.id)
        }.let { values ->
            when (sort) {
                "oldest" -> values.sortedBy { it.timestamp }
                "largest" -> values.sortedByDescending { it.sizeKb }
                "name" -> values.sortedBy { it.name.lowercase() }
                "source" -> values.sortedWith(compareBy<CachedMediaRow> { it.boardId }.thenBy { it.threadNumber })
                else -> values.sortedByDescending { it.timestamp }
            }
        }
    }
    val visibleCache = remember(cachedMedia, query, filter, sort, favoriteIds) {
        cachedMedia.filter { item ->
            (query.isBlank() || item.name.contains(query, true) ||
                item.boardId.contains(query, true) || item.threadTitle.contains(query, true) ||
                item.postNumber.toString().contains(query)) && matchesType(item.kind, item.id)
        }.let { values ->
            when (sort) {
                "oldest" -> values.sortedBy { it.timestamp }
                "largest" -> values.sortedByDescending { it.sizeKb }
                "name" -> values.sortedBy { it.name.lowercase() }
                "source" -> values.sortedWith(compareBy<CachedMediaRow> { it.boardId }.thenBy { it.threadNumber })
                else -> values.sortedByDescending { it.timestamp }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Медиатека", fontWeight = FontWeight.SemiBold)
                        Text(
                            when (section) {
                                "saved" -> "Сохранённые оригиналы · ${saved.size}"
                                "downloaded" -> "Оригиналы из офлайн-архивов · ${archivedMedia.size}"
                                "cache" -> "Оригиналы из кэша · ${cachedMedia.size}"
                                else -> "Офлайн-архивы"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (section == "cache") {
                        TextButton(onClick = { cacheRefresh++ }, enabled = !cacheScanning) {
                            Text("Обновить")
                        }
                    }
                    if (section == "downloaded") {
                        TextButton(onClick = { archiveRefresh++ }, enabled = !archiveScanning) {
                            Text("Обновить")
                        }
                    }
                    if (section == "archives" && (archives.isNotEmpty() || jobs.isNotEmpty())) {
                        TextButton(onClick = { scope.launch { downloadManager.clearAll() } }) {
                            Text("Удалить всё")
                        }
                    }
                }
            )
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            PrimaryTabRow(selectedTabIndex = when (section) { "downloaded" -> 1; "cache" -> 2; "archives" -> 3; else -> 0 }) {
                Tab(section == "saved", { section = "saved" }, text = { Text("Сохранённое") })
                Tab(section == "downloaded", { section = "downloaded" }, text = { Text("Файлы архивов") })
                Tab(section == "cache", { section = "cache" }, text = { Text("Кэш") })
                Tab(section == "archives", { section = "archives" }, text = { Text("Архивы") })
            }
            if (section != "archives") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    singleLine = true, label = { Text("Поиск по имени, доске или треду") }
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("all" to "Все", "images" to "Фото", "video" to "Видео", "audio" to "Аудио", "other" to "Другие", "favorites" to "Избранное").forEach { (key, title) ->
                        FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(title) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { expanded = true }) {
                            Text("Сортировка: " + when (sort) {
                                "oldest" -> "старые"; "largest" -> "размер"; "name" -> "имя"; "source" -> "источник"; else -> "новые"
                            })
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("newest" to "Сначала новые", "oldest" to "Сначала старые",
                                "largest" to "Сначала большие", "name" to "По имени", "source" to "По источнику").forEach { (key, title) ->
                                DropdownMenuItem(text = { Text(title) }, onClick = { sort = key; expanded = false })
                            }
                        }
                    }
                }
            }
            when (section) {
                "saved" -> if (visibleSaved.isEmpty()) {
                    EmptyMediaState(if (saved.isEmpty()) "Пока нет сохранённых файлов. Сохраняйте вложения прямо из постов." else "Ничего не найдено.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleSaved, key = { it.id }) { item ->
                            MediaLibraryRow(
                                name = item.name,
                                source = "${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()}",
                                onOpen = { onOpenThread(item.boardId, item.threadNumber, item.threadTitle) },
                                trailing = {
                                    Row {
                                        TextButton(onClick = { toggleFavorite(item.id) }) { Text(if (item.id in favoriteIds) "★" else "☆") }
                                        TextButton(onClick = { pendingRemoval = item }) { Text("Удалить") }
                                    }
                                }
                            )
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
                    else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleArchived, key = { it.id }) { item ->
                            MediaLibraryRow(
                                name = item.name,
                                source = "${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()} · офлайн-оригинал",
                                onOpen = {
                                    selectedMedia = item.boardId to ThreadMediaItem(
                                        item.postNumber, MediaAttachment(path = item.path, name = item.name, sizeKb = item.sizeKb)
                                    )
                                },
                                trailing = {
                                    Row {
                                        TextButton(onClick = { toggleFavorite(item.id) }) { Text(if (item.id in favoriteIds) "★" else "☆") }
                                        TextButton(onClick = { onOpenThread(item.boardId, item.threadNumber, item.threadTitle) }) { Text("Тред") }
                                    }
                                }
                            )
                        }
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
                    else -> LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleCache, key = { it.id }) { item ->
                            MediaLibraryRow(
                                name = item.name,
                                source = "${item.boardId} · тред №${item.threadNumber} · пост №${item.postNumber}",
                                details = "${item.sizeKb} КБ · ${item.kind.name.lowercase()} · локальный оригинал",
                                onOpen = {
                                    selectedMedia = item.boardId to ThreadMediaItem(
                                        item.postNumber, MediaAttachment(path = item.path, name = item.name, sizeKb = item.sizeKb)
                                    )
                                },
                                trailing = {
                                    Row {
                                        TextButton(onClick = { toggleFavorite(item.id) }) { Text(if (item.id in favoriteIds) "★" else "☆") }
                                        TextButton(onClick = { onOpenThread(item.boardId, item.threadNumber, item.threadTitle) }) { Text("Тред") }
                                    }
                                }
                            )
                        }
                    }
                }
                else -> {
                    if (archives.isEmpty() && jobs.isEmpty()) {
                        EmptyMediaState("Офлайн-архивов пока нет. Откройте тред и нажмите «Офлайн», чтобы сохранить его вместе с оригиналами вложений.")
                    } else {
                        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(jobs, key = { "job:" + it.id }) { job ->
                                ElevatedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(job.title.ifBlank { "Тред №${job.threadNumber}" }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                            Text(if (job.isCancelling) "Отмена…" else if (job.isPaused) "Пауза" else if (job.error != null) "Ошибка" else "${(job.fraction * 100).toInt()}%")
                                        }
                                        if (job.error != null) Text(job.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        else {
                                            LinearProgressIndicator(progress = { job.fraction }, modifier = Modifier.fillMaxWidth())
                                            Text("${job.completedFiles} из ${job.totalFiles} файлов · ${formatArchiveBytes(job.bytesDownloaded)} из ${formatArchiveBytes(job.expectedBytes)}" + (job.currentFileName?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (job.error != null) TextButton(onClick = { downloadManager.retry(job.id) }) { Text("Повторить") }
                                            else if (job.isPaused) TextButton(onClick = { downloadManager.resume(job.id) }) { Text("Продолжить") }
                                            else TextButton(onClick = { downloadManager.pause(job.id) }, enabled = !job.isCancelling) { Text("Пауза") }
                                            Spacer(Modifier.weight(1f))
                                            TextButton(onClick = { downloadManager.cancel(job.id) }, enabled = !job.isCancelling) { Text("Отмена") }
                                        }
                                    }
                                }
                            }
                            items(archives, key = { "archive:" + it.id }) { entry ->
                                ElevatedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(entry.title.ifBlank { "Тред №${entry.threadNumber}" }, fontWeight = FontWeight.SemiBold)
                                        Text("${entry.boardId} · тред №${entry.threadNumber} · ${entry.postCount} постов · ${entry.mediaCount} вложений", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${formatArchiveBytes(entry.totalBytes)} · ${if (entry.missingFiles > 0) "неполные вложения: ${entry.missingFiles}" else "готов к офлайн-чтению"}", style = MaterialTheme.typography.labelSmall, color = if (entry.missingFiles > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = { onOpenThread(entry.boardId, entry.threadNumber, entry.title) }) { Text("Открыть") }
                                            Spacer(Modifier.weight(1f))
                                            TextButton(onClick = { pendingArchiveRemoval = entry }) { Text("Удалить") }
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
    pendingArchiveRemoval?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingArchiveRemoval = null },
            title = { Text("Удалить офлайн-архив?") },
            text = { Text("Тред №${entry.threadNumber} и вложения, которые больше не используются другими архивами, будут удалены.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingArchiveRemoval = null
                    scope.launch { downloadManager.removeArchive(entry) }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingArchiveRemoval = null }) { Text("Отмена") } }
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
        selectedMedia?.let { (boardId, mediaItem) ->
            ThreadMediaViewer(
                items = listOf(mediaItem),
                initialIndex = 0,
                boardId = boardId,
                repository = mediaRepository,
                onDismiss = { selectedMedia = null }
            )
        }
}

@Composable
private fun MediaLibraryRow(
    name: String,
    source: String,
    details: String,
    onOpen: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun EmptyMediaState(message: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


private fun formatArchiveBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes Б"
    bytes < 1024L * 1024L -> String.format("%.1f КБ", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format("%.1f МБ", bytes / (1024.0 * 1024.0))
    else -> String.format("%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
}
