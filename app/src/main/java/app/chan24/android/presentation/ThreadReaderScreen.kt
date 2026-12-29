@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.chan24.android.presentation

import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.MediaKind
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.ContentFilterEvaluator
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.ThreadCollectionsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

private data class ReaderMediaIndex(
    val items: List<ThreadMediaItem>,
    val indicesByPost: Map<Int, Map<String, Int>>
)

private data class TranslatedPostHtml(
    val sourceHtml: String,
    val sourcePlainText: String,
    val translatedHtml: String
)

private data class FreshPostSummary(
    val count: Int,
    val firstPostNumber: Int?
)

@OptIn(ExperimentalMaterial3Api::class)
@androidx.media3.common.util.UnstableApi
@Composable
fun ThreadReaderScreen(
    boardTitle: String,
    viewModel: ThreadReaderViewModel,
    mediaRepository: MediaRepository,
    libraryStore: ThreadLibraryStore,
    savedMediaStore: app.chan24.android.data.SavedMediaStore,
    offlineDownloadManager: app.chan24.android.data.OfflineDownloadManager,
    threadCollectionsStore: ThreadCollectionsStore,
    onBack: () -> Unit,
    initialTargetPost: Int = 0,
    onTargetHandled: () -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    val threadCollections by threadCollectionsStore.collections.collectAsStateWithLifecycle()
    val archiveJobs by offlineDownloadManager.jobs.collectAsStateWithLifecycle()
    val myPosts by viewModel.myPostsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appPrefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val contentFilterStore = remember { ContentFilterStore.getInstance(context) }
    val contentFilters by contentFilterStore.state.collectAsStateWithLifecycle()
    var preferenceRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(appPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> preferenceRevision++ }
        appPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { appPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val disableMedia = remember(preferenceRevision) { appPrefs.getBoolean("disableMedia", false) }
    var hideMediaInFeed by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(appPrefs.getBoolean("readingHideMedia", false)) }
    val expandThreads = remember(preferenceRevision) { appPrefs.getBoolean("expandThreads", false) }
    val expandGallery = remember(preferenceRevision) { appPrefs.getBoolean("expandGallery", false) }
    val expandPosts = remember(preferenceRevision) { appPrefs.getBoolean("expandPosts", false) }
    val showMediaExt = remember(preferenceRevision) { appPrefs.getBoolean("showMediaExt", false) }
    val showMediaSize = remember(preferenceRevision) { appPrefs.getBoolean("showMediaSize", false) }
    val videoInline = remember(preferenceRevision) { appPrefs.getBoolean("videoInline", false) }
    val autoRefresh = remember(preferenceRevision) { appPrefs.getBoolean("autoRefresh", true) }
    val slowConnection = remember(preferenceRevision) { appPrefs.getBoolean("slowConnection", false) }
    val paranoia = remember(preferenceRevision) { appPrefs.getBoolean("paranoia", false) }
    val hideTopBar = remember(preferenceRevision) { appPrefs.getBoolean("hideTopBar", true) }
    val readingDensity = remember(preferenceRevision) { appPrefs.getInt("readingDensity", 1).coerceIn(0, 2) }
    val clipboard = LocalClipboardManager.current
    val metrics = LocalReaderMetrics.current
    val threadSpacing = maxOf(4, metrics.threadPostSpacing + when (readingDensity) { 0 -> -3; 2 -> 4; else -> 0 })
    val threadTitle = remember(state.posts, state.threadNumber) {
        state.posts.firstOrNull()?.subject?.takeIf { it.isNotBlank() } ?: "Тред №${state.threadNumber}"
    }
    val archiveJob = archiveJobs.firstOrNull { it.boardId == state.boardId && it.threadNumber == state.threadNumber }
    val topBarScrollBehavior = if (hideTopBar) TopAppBarDefaults.enterAlwaysScrollBehavior() else null
    val archivePreparing = offlineDownloadManager.isPreparing(state.boardId, state.threadNumber)
    val progressKey = "${state.boardId}/${state.threadNumber}"
    // "N новых" capsule (iOS ThreadVM.newCount/firstNew): posts after the read mark that existed when the thread was opened.
    val readAtOpen = remember(progressKey) { if (paranoia) 0 else library.readProgress[progressKey] ?: 0 }
    var seenMax by remember(progressKey) { mutableIntStateOf(readAtOpen) }
    val readerMediaIndex by produceState(
        initialValue = ReaderMediaIndex(emptyList(), emptyMap()),
        state.posts
    ) {
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            val items = state.posts.flatMap { post ->
                post.files.map { ThreadMediaItem(post.number, it) }
            }
            val index = mutableMapOf<Int, MutableMap<String, Int>>()
            items.forEachIndexed { mediaIndex, item ->
                index.getOrPut(item.postNumber) { linkedMapOf() }.putIfAbsent(item.file.path, mediaIndex)
            }
            ReaderMediaIndex(items, index.mapValues { (_, paths) -> paths.toMap() })
        }
    }
    val mediaItems = readerMediaIndex.items
    val mediaIndicesByPost = readerMediaIndex.indicesByPost
    var viewerIndex by rememberSaveable(state.boardId, state.threadNumber) { mutableIntStateOf(-1) }
    var galleryVisible by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var composeVisible by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var composeInitialText by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf("") }
    val bookmarked = library.bookmarks.any { it.boardId == state.boardId && it.number == state.threadNumber }
    var showCollectionPicker by remember { mutableStateOf(false) }
    var showCreateCollection by remember { mutableStateOf(false) }
    var newCollectionName by rememberSaveable { mutableStateOf("") }
    var collectionError by remember { mutableStateOf<String?>(null) }
    val ownPostNumbers = remember(myPosts.entries, state.boardId, state.threadNumber) {
        myPosts.entries.asSequence().filter { it.boardId == state.boardId && it.threadNumber == state.threadNumber }
            .map { it.number }.toSet()
    }
    var restoredScroll by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var searchVisible by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var readerMenuExpanded by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var infoDialogVisible by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var bulkSaveInProgress by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var bulkSaveStatus by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf<String?>(null) }
    var searchIndex by rememberSaveable(state.boardId, state.threadNumber) { mutableIntStateOf(0) }
    var query by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf("") }
    var showFilteredPosts by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var mediaOnly by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val translatedPosts = remember(state.boardId, state.threadNumber) { mutableStateMapOf<Int, TranslatedPostHtml>() }
    var showTranslation by rememberSaveable(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var translatingThread by remember(state.boardId, state.threadNumber) { mutableStateOf(false) }
    var translationNotice by remember(state.boardId, state.threadNumber) { mutableStateOf<String?>(null) }
    // The post list and translation-cache size change only when the answer can change.
    // Avoid rescanning every post during unrelated UI recompositions.
    val hasUntranslatedPosts = remember(state.posts, translatedPosts.size) {
        state.posts.any { post ->
            val cached = translatedPosts[post.number]
            cached == null || cached.sourceHtml != post.html || cached.sourcePlainText != post.plainText
        }
    }

    fun toggleThreadTranslation() {
        if (translatingThread) {
            translationNotice = "Перевод уже выполняется."
            return
        }
        if (showTranslation && !hasUntranslatedPosts) {
            showTranslation = false
            translationNotice = null
            return
        }
        if (Build.VERSION.SDK_INT < 31) {
            translationNotice = "Встроенный офлайн-перевод доступен начиная с Android 12."
            return
        }
        val postsToTranslate = state.posts.filter { post ->
            val cached = translatedPosts[post.number]
            cached == null || cached.sourceHtml != post.html || cached.sourcePlainText != post.plainText
        }
        if (postsToTranslate.isEmpty()) {
            showTranslation = translatedPosts.isNotEmpty()
            return
        }
        translatingThread = true
        translationNotice = null
        scope.launch {
            try {
                val plans = withContext(kotlinx.coroutines.Dispatchers.Default) {
                    postsToTranslate.associate { post ->
                        post.number to ThreadTranslationPlan.pieces(post.html.ifBlank { post.plainText })
                    }
                }
                val requests = withContext(kotlinx.coroutines.Dispatchers.Default) {
                    postsToTranslate.flatMap { post ->
                        ThreadTranslationPlan.requests(post.number, plans.getValue(post.number))
                    }
                }
                val translated = if (requests.isEmpty()) emptyMap()
                    else AndroidSystemPostTranslator.translate(context, requests)
                val translatedEntries = withContext(kotlinx.coroutines.Dispatchers.Default) {
                    postsToTranslate.associate { post ->
                        post.number to TranslatedPostHtml(
                            sourceHtml = post.html,
                            sourcePlainText = post.plainText,
                            translatedHtml = ThreadTranslationPlan.assemble(
                                post.number, plans.getValue(post.number), translated
                            )
                        )
                    }
                }
                val currentPosts = viewModel.state.value.posts.associateBy { it.number }
                // Publish the completed translation cache as one snapshot. Updating a
                // SnapshotStateMap once per post can trigger hundreds of intermediate
                // recompositions on long threads, even though the UI only needs the
                // final translated state.
                val applicableEntries = translatedEntries.filter { (number, entry) ->
                    val current = currentPosts[number]
                    current != null && current.html == entry.sourceHtml &&
                        current.plainText == entry.sourcePlainText
                }
                androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                    applicableEntries.forEach { (number, entry) ->
                        translatedPosts[number] = entry
                    }
                }
                val applied = applicableEntries.size
                if (applied > 0) {
                    showTranslation = true
                    translationNotice = "Перевод готов. Обработано постов: " + applied + "."
                } else {
                    translationNotice = "Посты изменились во время перевода. Повторите попытку."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                translationNotice = error.message ?: "Не удалось выполнить офлайн-перевод."
            } finally {
                translatingThread = false
            }
        }
    }
    LaunchedEffect(state.posts) {
        val currentPosts = state.posts.associateBy { it.number }
        translatedPosts.keys.toList().forEach { number ->
            val cached = translatedPosts[number] ?: return@forEach
            val current = currentPosts[number]
            if (current == null || current.html != cached.sourceHtml || current.plainText != cached.sourcePlainText) {
                translatedPosts.remove(number)
            }
        }
        if (translatedPosts.isEmpty()) showTranslation = false
    }

    var pendingGalleryItems by remember { mutableStateOf<List<ThreadMediaItem>>(emptyList()) }
    var gallerySaveInProgress by remember { mutableStateOf(false) }
    fun performGallerySave(items: List<ThreadMediaItem>) {
        scope.launch {
            gallerySaveInProgress = true
            var saved = 0
            var failed = 0
            val supported = items.filter { it.file.kind in setOf(MediaKind.IMAGE, MediaKind.GIF, MediaKind.VIDEO, MediaKind.VLC) }
            supported.forEach { item ->
                try {
                    saveMediaToGallery(context, state.boardId, item, mediaRepository)
                    saved++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed++
                }
            }
            bulkSaveStatus = "В галерею телефона сохранено: $saved из ${supported.size}" +
                if (failed > 0) " · ошибок: $failed" else ""
            gallerySaveInProgress = false
        }
    }
    val gallerySavePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val queued = pendingGalleryItems
        pendingGalleryItems = emptyList()
        if (granted && queued.isNotEmpty()) performGallerySave(queued)
        else if (!granted) bulkSaveStatus = "Нет разрешения на сохранение в галерею телефона."
    }
    fun requestGallerySave(items: List<ThreadMediaItem>) {
        if (items.isEmpty()) return
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingGalleryItems = items
            gallerySavePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            performGallerySave(items)
        }
    }
    // Filter evaluation and reply indexing depend on thread data, not on the
    // current search text. Build this base once per thread/filter revision.
    val readerBaseData by produceState(
        initialValue = ReaderBaseData(
            hiddenPostIds = emptySet(),
            postLookup = ThreadPostLookup(emptyMap(), emptyMap(), null)
        ),
        state.posts,
        contentFilters,
        state.boardId
    ) {
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            val evaluator = ContentFilterEvaluator(state.boardId, contentFilters)
            val hidden = state.posts.asSequence()
                .filter(evaluator::isHidden)
                .map { it.number }
                .toSet()
            val lookup = ThreadPostLookupBuilder.build(state.posts)
            ReaderBaseData(hidden, lookup)
        }
    }
    val hiddenPostIds = readerBaseData.hiddenPostIds
    val postLookup = readerBaseData.postLookup

    // Search and display toggles only re-filter the existing thread data. Typing
    // no longer rebuilds the reply index or re-runs potentially expensive regexes.
    val visiblePosts by produceState(
        initialValue = emptyList<ThreadPost>(),
        state.posts,
        readerBaseData,
        query,
        showFilteredPosts,
        mediaOnly
    ) {
        // Typing quickly should cancel the previous search before scanning a large thread.
        if (query.isNotBlank()) delay(120)
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            state.posts.filter { post ->
                (showFilteredPosts || post.number !in readerBaseData.hiddenPostIds) &&
                    (!mediaOnly || post.files.isNotEmpty()) &&
                    ThreadPostSearch.matches(post, query)
            }
        }
    }
    var branchRoot by remember { mutableStateOf<BranchNode?>(null) }
    var branchPath by remember { mutableStateOf<List<BranchNode>>(emptyList()) }
    fun openBranch(node: BranchNode) {
        branchRoot = node
        branchPath = emptyList()
    }
    fun navigateBranch(node: BranchNode) {
        val initial = branchRoot ?: return
        branchPath = BranchNavigationPath.updated(branchPath, initial, node)
    }

    LaunchedEffect(state.posts) {
        if (state.posts.isNotEmpty()) libraryStore.updateBookmarkActivity(state.boardId, state.threadNumber, state.posts)
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(autoRefresh, slowConnection, state.boardId, state.threadNumber) {
        if (autoRefresh && !slowConnection) {
            // iOS refreshes only while the screen is active; do not poll in the background.
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (true) {
                    delay(30_000)
                    if (!viewModel.state.value.isLoading && !viewModel.state.value.isShowingCache && !viewModel.state.value.isGone) viewModel.refresh()
                }
            }
        }
    }

    LaunchedEffect(visiblePosts.isNotEmpty(), restoredScroll, initialTargetPost, paranoia) {
        if (visiblePosts.isNotEmpty() && !restoredScroll) {
            val targetPost = initialTargetPost.takeIf { it > 0 }
                ?: if (paranoia) null else library.scrollPositions[progressKey] ?: library.readProgress[progressKey]
            // iOS restores to the nearest existing post at or before the saved one.
            val index = targetPost?.let { target ->
                if (initialTargetPost > 0) visiblePosts.indexOfFirst { it.number >= target }.takeIf { it >= 0 } ?: visiblePosts.lastIndex
                else visiblePosts.indexOfLast { it.number <= target }.coerceAtLeast(0)
            } ?: -1
            if (index >= 0) {
                val offset = if (initialTargetPost > 0) 0 else library.scrollOffsets[progressKey] ?: 0
                listState.scrollToItem(index, offset)
            }
            restoredScroll = true
            if (initialTargetPost > 0) onTargetHandled()
        }
    }
    LaunchedEffect(initialTargetPost, visiblePosts) {
        if (initialTargetPost > 0 && restoredScroll && visiblePosts.isNotEmpty()) {
            val found = visiblePosts.indexOfFirst { it.number >= initialTargetPost }
            val index = if (found >= 0) found else visiblePosts.lastIndex
            if (index >= 0) listState.animateScrollToItem(index)
            onTargetHandled()
        }
    }

    LaunchedEffect(query) { searchIndex = 0 }

    LaunchedEffect(visiblePosts, query) {
        if (query.isNotBlank()) return@LaunchedEffect
        snapshotFlow {
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            Triple(
                visibleItems.firstOrNull()?.index ?: -1,
                visibleItems.lastOrNull()?.index ?: -1,
                listState.firstVisibleItemScrollOffset
            )
        }
            .distinctUntilChanged()
            .collect { (firstIndex, lastIndex, firstOffset) ->
                visiblePosts.getOrNull(lastIndex)?.let { post ->
                    libraryStore.markRead(state.boardId, state.threadNumber, post.number)
                    if (post.number > seenMax) seenMax = post.number
                }
                visiblePosts.getOrNull(firstIndex)?.let { post ->
                    libraryStore.setScrollPosition(state.boardId, state.threadNumber, post.number, firstOffset)
                }
            }
    }

    DisposableEffect(viewModel) {
        viewModel.activate()
        onDispose { viewModel.deactivate() }
    }

    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            title = {
                Box {
                    TextButton(onClick = { readerMenuExpanded = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Column {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(threadTitle, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Icon(androidx.compose.material.icons.Icons.Filled.ArrowDropDown, contentDescription = null)
                            }
                            Text(if (query.isBlank()) "${state.posts.size} постов" else "Найдено: ${visiblePosts.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    ModernDropdownMenu(expanded = readerMenuExpanded, onDismissRequest = { readerMenuExpanded = false }) {
                        ModernDropdownMenuItem(text = { Text("Информация о треде") }, onClick = { infoDialogVisible = true; readerMenuExpanded = false })
                        ModernDropdownMenuItem(text = { Text("Галерея (${mediaItems.size})") }, enabled = mediaItems.isNotEmpty(), onClick = { galleryVisible = true; readerMenuExpanded = false })
                        ModernDropdownMenuItem(text = { Text(if (mediaOnly) "Показать весь тред" else "Только медиа") }, onClick = { mediaOnly = !mediaOnly; readerMenuExpanded = false })
                        ModernDropdownMenuItem(text = { Text(if (hideMediaInFeed) "Показывать медиа при чтении" else "Скрывать медиа при чтении") }, onClick = {
                            hideMediaInFeed = !hideMediaInFeed
                            appPrefs.edit().putBoolean("readingHideMedia", hideMediaInFeed).apply()
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text(if (showFilteredPosts) "Скрыть посты по фильтрам" else "Показывать скрытые фильтрами") }, onClick = { showFilteredPosts = !showFilteredPosts; readerMenuExpanded = false })
                        if (state.boardId.startsWith("4:")) {
                            ModernDropdownMenuItem(
                                text = {
                                    Text(when {
                                        translatingThread -> "Перевожу тред…"
                                        showTranslation && !hasUntranslatedPosts -> "Показать оригинал"
                                        showTranslation -> "Перевести новые посты"
                                        else -> "Перевести на русский"
                                    })
                                },
                                enabled = !translatingThread && state.posts.isNotEmpty(),
                                onClick = { readerMenuExpanded = false; toggleThreadTranslation() }
                            )
                        }
                        ModernDropdownMenuItem(text = { Text(if (bookmarked) "Убрать из закладок" else "Добавить в закладки") }, onClick = {
                            libraryStore.toggleBookmark(state.boardId, state.threadNumber, threadTitle)
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text("Добавить в подборку") }, onClick = {
                            readerMenuExpanded = false
                            collectionError = null
                            showCollectionPicker = true
                        })
                        val lastReadNumber = if (paranoia) 0 else library.readProgress[progressKey] ?: 0
                        if (lastReadNumber > 0) ModernDropdownMenuItem(text = { Text("К последнему прочитанному · №$lastReadNumber") }, onClick = {
                            val index = visiblePosts.indexOfFirst { it.number >= lastReadNumber }
                            if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text("В начало") }, onClick = { if (state.posts.isNotEmpty()) scope.launch { listState.animateScrollToItem(0) }; readerMenuExpanded = false })
                        ModernDropdownMenuItem(text = { Text("К последнему посту") }, onClick = { if (visiblePosts.isNotEmpty()) scope.launch { listState.animateScrollToItem(visiblePosts.lastIndex) }; readerMenuExpanded = false })
                        HorizontalDivider()
                        ModernDropdownMenuItem(text = { Text(when { archivePreparing -> "Подготовка офлайн-копии…"; archiveJob?.error != null -> "Повторить загрузку"; archiveJob != null -> "Офлайн-копия загружается…"; offlineDownloadManager.isArchived(state.boardId, state.threadNumber) -> "Обновить офлайн-копию"; else -> "Скачать тред" }) }, enabled = !archivePreparing && (archiveJob == null || archiveJob.error != null), onClick = {
                            if (archiveJob?.error != null) offlineDownloadManager.retry(archiveJob.id)
                            else offlineDownloadManager.request(state.boardId, state.threadNumber, threadTitle)
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text(if (bulkSaveInProgress) "Сохраняю медиа…" else "Сохранить медиа в приложении") }, enabled = mediaItems.isNotEmpty() && !bulkSaveInProgress, onClick = {
                            readerMenuExpanded = false
                            bulkSaveInProgress = true
                            bulkSaveStatus = null
                            scope.launch {
                                var saved = 0
                                var existing = 0
                                var failed = 0
                                val title = threadTitle
                                state.posts.forEach { post ->
                                    post.files.forEach { file ->
                                        runCatching { savedMediaStore.save(state.boardId, state.threadNumber, title, post.number, file, mediaRepository) }
                                            .onSuccess { if (it) saved++ else existing++ }
                                            .onFailure { failed++ }
                                    }
                                }
                                bulkSaveStatus = "Сохранено: $saved · уже было: $existing · ошибок: $failed"
                                bulkSaveInProgress = false
                            }
                        })
                        ModernDropdownMenuItem(
                            text = { Text(if (gallerySaveInProgress) "Сохраняю в галерею…" else "Сохранить медиа в галерею телефона") },
                            enabled = mediaItems.any { it.file.kind in setOf(MediaKind.IMAGE, MediaKind.GIF, MediaKind.VIDEO, MediaKind.VLC) } && !gallerySaveInProgress,
                            onClick = {
                                readerMenuExpanded = false
                                requestGallerySave(mediaItems)
                            }
                        )
                        ModernDropdownMenuItem(text = { Text("Копировать ссылку на тред") }, onClick = {
                            val url = PostWebLinkBuilder.url(state.boardId, state.threadNumber, state.threadNumber)
                            if (url != null) clipboard.setText(AnnotatedString(url))
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text("Открыть в браузере") }, onClick = {
                            val url = PostWebLinkBuilder.url(state.boardId, state.threadNumber, state.threadNumber)
                            if (url != null) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            readerMenuExpanded = false
                        })
                        ModernDropdownMenuItem(text = { Text("Поделиться ссылкой") }, onClick = {
                            val url = PostWebLinkBuilder.url(state.boardId, state.threadNumber, state.threadNumber)
                            if (url != null) runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url) }, "Поделиться ссылкой")) }
                            readerMenuExpanded = false
                        })
                    }
                }
            },
            navigationIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                    IconButton(onClick = { viewModel.refresh(true) }, enabled = !state.isLoading) { Icon(Icons.Filled.Refresh, contentDescription = "Обновить") }
                }
            },
            actions = {
                IconButton(onClick = { searchVisible = !searchVisible; if (!searchVisible) query = "" }) { Icon(if (searchVisible) Icons.Filled.Close else Icons.Filled.Search, contentDescription = "Поиск") }
                IconButton(onClick = { composeInitialText = ""; composeVisible = true }) { Icon(Icons.Filled.Reply, contentDescription = "Ответить") }
            },
            scrollBehavior = topBarScrollBehavior
        )
    }) { insets ->
        val scrollModifier = if (topBarScrollBehavior != null) Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection) else Modifier
        Column(Modifier.fillMaxSize().then(scrollModifier).padding(insets)) {
            if (searchVisible) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    singleLine = true,
                    placeholder = { Text("Поиск по тексту, автору, файлам и номеру") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Очистить") } }
                )
            }
            if (query.isNotBlank() && visiblePosts.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("${searchIndex.coerceIn(0, visiblePosts.lastIndex) + 1} из ${visiblePosts.size}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { searchIndex = (searchIndex - 1 + visiblePosts.size) % visiblePosts.size; scope.launch { listState.animateScrollToItem(searchIndex) } }) { Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp, contentDescription = "Предыдущее") }
                    IconButton(onClick = { searchIndex = (searchIndex + 1) % visiblePosts.size; scope.launch { listState.animateScrollToItem(searchIndex) } }) { Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = "Следующее") }
                }
            }
            if (translatingThread) {
                Text("Перевожу тред…", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            translationNotice?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            bulkSaveStatus?.let { Text(it, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            if (state.isLoading && state.posts.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator()
                    Text("Загрузка…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            state.errorMessage?.let { message ->
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { viewModel.refresh(true) }, enabled = !state.isLoading) { Text("Повторить") }
                    if (state.posts.isEmpty()) {
                        val webUrl = PostWebLinkBuilder.url(state.boardId, state.threadNumber, state.threadNumber)
                        if (webUrl != null) {
                            TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))) } }) {
                                Text("Открыть на сайте (там может быть архив)", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            state.notice?.let {
                Text(it, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.error)
            }
            if (state.posts.isNotEmpty() && visiblePosts.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Нет подходящих постов", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Попробуйте изменить поиск или отключить фильтр «Только с медиа». Посты также могут скрываться правилами фильтрации.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { query = ""; mediaOnly = false }) { Text("Сбросить поиск и фильтр") }
                }
            }
            var pulling by remember { mutableStateOf(false) }
            LaunchedEffect(pulling) {
                if (pulling) {
                    delay(500)
                    viewModel.state.first { !it.isLoading }
                    pulling = false
                }
            }
            PullToRefreshBox(
                isRefreshing = pulling,
                onRefresh = { pulling = true; viewModel.refresh(true) },
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(threadSpacing.dp)
            ) {
                items(visiblePosts, key = { it.number }) { post ->
                    PostCard(
                        post = translatedPosts[post.number]?.takeIf {
                            showTranslation && it.sourceHtml == post.html && it.sourcePlainText == post.plainText
                        }?.let { post.copy(html = it.translatedHtml) } ?: post,
                        boardId = state.boardId,
                        threadNumber = state.threadNumber,
                        allowCopyLink = !state.isShowingCache,
                        onReply = { composeInitialText = ">>${post.number}\n"; composeVisible = true },
                        onReplyWithQuote = {
                            // iOS quotedReply: >>N, then every line of the post prefixed with ">".
                            val quoted = post.plainText.trim().lines().joinToString("\n") { if (it.isEmpty()) ">" else ">$it" }
                            composeInitialText = ">>${post.number}\n$quoted\n\n"
                            composeVisible = true
                        },
                        mediaRepository = mediaRepository,
                        mediaIndicesByPost = mediaIndicesByPost,
                        isOwnPost = post.number in ownPostNumbers,
                        isReplyToOwnPost = post.references.any { it in ownPostNumbers },
                        filtered = post.number in hiddenPostIds,
                        onAllowPost = { contentFilterStore.addException(state.boardId, post.number) },
                        hideMediaInFeed = disableMedia || hideMediaInFeed,
                        expandMedia = expandThreads,
                        showMediaExt = showMediaExt,
                        showMediaSize = showMediaSize,
                        videoInline = videoInline,
                        readingDensity = readingDensity,
                        replyCount = if (mediaOnly) 0 else postLookup.replies[post.number]?.size ?: 0,
                        onReplies = { openBranch(BranchNode(post.number, BranchMode.REPLIES)) },
                        onNavigateToPost = { target -> openBranch(BranchNode(target, BranchMode.POST)) },
                        onOpenMedia = { viewerIndex = it },
                        onSaveMedia = { file, postNumber ->
                            scope.launch {
                                runCatching {
                                    savedMediaStore.save(
                                        state.boardId, state.threadNumber,
                                        threadTitle,
                                        postNumber, file, mediaRepository
                                    )
                                }
                            }
                        },
                        onSaveMediaToGallery = { file, postNumber -> requestGallerySave(listOf(ThreadMediaItem(postNumber, file))) }
                    )
                }
            }
            val freshPosts by produceState(
                initialValue = FreshPostSummary(0, null),
                state.posts,
                readAtOpen
            ) {
                value = withContext(kotlinx.coroutines.Dispatchers.Default) {
                    var count = 0
                    var firstPostNumber: Int? = null
                    if (readAtOpen > 0) {
                        state.posts.forEach { post ->
                            if (post.number > readAtOpen) {
                                count++
                                if (firstPostNumber == null) firstPostNumber = post.number
                            }
                        }
                    }
                    FreshPostSummary(count, firstPostNumber)
                }
            }
            val firstNew = freshPosts.firstPostNumber
            if (firstNew != null && seenMax < firstNew) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 44.dp, bottom = 16.dp)
                        .clickable {
                            val index = visiblePosts.indexOfFirst { it.number >= firstNew }
                            if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                        },
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    shadowElevation = 4.dp
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(androidx.compose.material.icons.Icons.Filled.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${freshPosts.count} новых", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }
            FastScrollThumb(listState, visiblePosts.size, label = { index ->
                visiblePosts.getOrNull(index)?.let { if (it.isOriginalPost) "OP" else "№${it.number}" } ?: ""
            })
            FastScrollArrows(listState, modifier = Modifier.padding(end = 44.dp, bottom = 76.dp))
            }
            }
        }
    }
    if (showCollectionPicker) {
        AlertDialog(
            onDismissRequest = { showCollectionPicker = false },
            title = { Text("Добавить в подборку") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (threadCollections.isEmpty()) {
                        Text("Подборок пока нет. Создайте первую подборку.")
                    } else {
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(threadCollections, key = { it.id }) { collection ->
                                TextButton(onClick = {
                                    threadCollectionsStore.addThread(
                                        collection.id,
                                        state.boardId,
                                        state.threadNumber,
                                        threadTitle
                                    )
                                    showCollectionPicker = false
                                }, modifier = Modifier.fillMaxWidth()) { Text(collection.name) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    newCollectionName = ""
                    collectionError = null
                    showCollectionPicker = false
                    showCreateCollection = true
                }) { Text("Создать подборку") }
            },
            dismissButton = { TextButton(onClick = { showCollectionPicker = false }) { Text("Отмена") } }
        )
    }
    if (showCreateCollection) {
        AlertDialog(
            onDismissRequest = { showCreateCollection = false },
            title = { Text("Новая подборка") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { OutlinedTextField(newCollectionName, { newCollectionName = it; collectionError = null }, singleLine = true, label = { Text("Название") }); collectionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = {
                TextButton(onClick = {
                    val id = threadCollectionsStore.create(newCollectionName)
                    if (id != null) {
                        threadCollectionsStore.addThread(
                            id,
                            state.boardId,
                            state.threadNumber,
                            threadTitle
                        )
                        showCreateCollection = false
                    } else collectionError = "Введите уникальное непустое название (до 40 символов)."
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreateCollection = false }) { Text("Отмена") } }
        )
    }
    if (infoDialogVisible) {
        AlertDialog(onDismissRequest = { infoDialogVisible = false },
            title = { Text("Информация о треде") },
            text = { Text("Доска: ${state.boardId}\nНомер треда: ${state.threadNumber}\nПостов: ${state.posts.size}\nВложений: ${mediaItems.size}\n${if (state.isShowingCache) "Показана локальная копия" else "Онлайн"}") },
            confirmButton = { TextButton(onClick = { infoDialogVisible = false }) { Text("Закрыть") } })
    }
    val confirmation by offlineDownloadManager.confirmation.collectAsStateWithLifecycle()
    confirmation?.takeIf { it.boardId == state.boardId && it.threadNumber == state.threadNumber }?.let { pending ->
        AlertDialog(
            onDismissRequest = { offlineDownloadManager.dismissConfirmation() },
            title = { Text(if (pending.isUpdate) "Обновить офлайн-архив?" else "Сохранить для офлайн-доступа?") },
            text = { Text("${pending.estimate.postCount} постов · ${pending.estimate.mediaCount} вложений\nПримерный размер: ${formatArchiveBytes(pending.estimate.estimatedBytes)}. Уже сохранённые оригиналы повторно скачиваться не будут.") },
            confirmButton = { TextButton(onClick = { offlineDownloadManager.confirm() }) { Text("Скачать") } },
            dismissButton = { TextButton(onClick = { offlineDownloadManager.dismissConfirmation() }) { Text("Отмена") } }
        )
    }
    val preparationError by offlineDownloadManager.preparationError.collectAsStateWithLifecycle()
    preparationError?.let { error ->
        AlertDialog(
            onDismissRequest = { offlineDownloadManager.dismissError() },
            title = { Text("Не удалось подготовить архив") },
            text = { Text(error) },
            confirmButton = { TextButton(onClick = { offlineDownloadManager.dismissError() }) { Text("Закрыть") } }
        )
    }
    branchRoot?.let { initial ->
        val activeNode = branchPath.lastOrNull() ?: initial
        val branchNumbers = if (activeNode.mode == BranchMode.REPLIES) {
            listOf(activeNode.number) + postLookup.replies[activeNode.number].orEmpty()
        } else {
            listOf(activeNode.number)
        }
        val rootPost = postLookup.byNumber[activeNode.number]
        ModalBottomSheet(
            onDismissRequest = { branchRoot = null; branchPath = emptyList() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    if (branchPath.isNotEmpty()) {
                        IconButton(onClick = { branchPath = branchPath.dropLast(1) }) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                    }
                    Text(
                        if (activeNode.mode == BranchMode.REPLIES) "Ответы на № ${activeNode.number}" else "Пост № ${activeNode.number}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = { branchRoot = null; branchPath = emptyList() }) { Text("Закрыть") }
                }
                if (activeNode.mode == BranchMode.REPLIES && rootPost != null) {
                    Text("Исходный пост", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (rootPost == null) {
                    Text("Пост № ${activeNode.number} не найден в этом треде.", Modifier.padding(16.dp))
                } else {
                    val quoteTargets = rootPost.references.distinct()
                        .filter { it != rootPost.number && it in postLookup.byNumber }
                        .takeLast(8).asReversed()
                    if (quoteTargets.isNotEmpty()) {
                        Text("Цитирует посты", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            quoteTargets.forEach { number ->
                                TextButton(onClick = { navigateBranch(BranchNode(number, BranchMode.POST)) }) {
                                    Text("Перейти к № $number")
                                }
                            }
                        }
                    }
                    if (activeNode.mode == BranchMode.REPLIES) {
                        Text("Ответы: ${postLookup.replies[activeNode.number].orEmpty().size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 640.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(threadSpacing.dp)
                    ) {
                        items(branchNumbers.distinct(), key = { it }) { number ->
                            val post = postLookup.byNumber[number]
                            if (post != null) {
                                PostCard(
                                    post = translatedPosts[post.number]?.takeIf {
                                        showTranslation && it.sourceHtml == post.html && it.sourcePlainText == post.plainText
                                    }?.let { post.copy(html = it.translatedHtml) } ?: post,
                                    boardId = state.boardId,
                                    threadNumber = state.threadNumber,
                                    allowCopyLink = !state.isShowingCache,
                                    onReply = { composeInitialText = ""; composeVisible = true },
                                    onReplyWithQuote = { composeInitialText = ">>${post.number}\n"; composeVisible = true },
                                    mediaRepository = mediaRepository,
                                    mediaIndicesByPost = mediaIndicesByPost,
                                    isOwnPost = post.number in ownPostNumbers,
                                    isReplyToOwnPost = post.references.any { it in ownPostNumbers },
                                    filtered = post.number in hiddenPostIds,
                                    onAllowPost = { contentFilterStore.addException(state.boardId, post.number) },
                                    hideMediaInFeed = disableMedia || hideMediaInFeed,
                                    expandMedia = expandPosts,
                                    showMediaExt = showMediaExt,
                                    showMediaSize = showMediaSize,
                                    videoInline = videoInline,
                                    readingDensity = readingDensity,
                                    replyCount = if (activeNode.mode == BranchMode.REPLIES && post.number == activeNode.number) 0
                                        else postLookup.replies[post.number]?.size ?: 0,
                                    onReplies = { navigateBranch(BranchNode(post.number, BranchMode.REPLIES)) },
                                    onNavigateToPost = { target -> navigateBranch(BranchNode(target, BranchMode.POST)) },
                                    onOpenMedia = { viewerIndex = it },
                                    onSaveMedia = { file, postNumber ->
                                        scope.launch {
                                            runCatching {
                                                savedMediaStore.save(
                                                    state.boardId, state.threadNumber,
                                                    threadTitle,
                                                    postNumber, file, mediaRepository
                                                )
                                            }
                                        }
                                    },
                                    onSaveMediaToGallery = { file, postNumber -> requestGallerySave(listOf(ThreadMediaItem(postNumber, file))) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (galleryVisible && mediaItems.isNotEmpty()) {
        ThreadGalleryScreen(
            mediaItems = mediaItems,
            boardId = state.boardId,
            threadNumber = state.threadNumber,
            threadTitle = threadTitle,
            expanded = expandGallery && !disableMedia,
            repository = mediaRepository,
            savedMediaStore = savedMediaStore,
            onOpenMedia = { index -> viewerIndex = index },
            onDismiss = { galleryVisible = false }
        )
    }
    if (viewerIndex >= 0 && mediaItems.isNotEmpty()) {
        ThreadMediaViewer(
            items = mediaItems,
            initialIndex = viewerIndex,
            boardId = state.boardId,
            repository = mediaRepository,
            savedMediaStore = savedMediaStore,
            threadNumber = state.threadNumber,
            threadTitle = threadTitle,
            allowSave = !paranoia,
            allowPrefetch = !paranoia,
            onDismiss = { viewerIndex = -1 },
            onOpenPost = { postNumber ->
                galleryVisible = false
                scope.launch {
                    delay(280)
                    val index = visiblePosts.indexOfFirst { it.number >= postNumber }
                    if (index >= 0) listState.animateScrollToItem(index)
                }
            }
        )
    }
    if (composeVisible) {
        PostingComposeDialog(
            boardId = state.boardId,
            threadNumber = state.threadNumber,
            initialText = composeInitialText,
            onDismiss = { composeVisible = false; composeInitialText = "" },
            onPosted = { number ->
                viewModel.recordOwnPost(number)
                composeVisible = false
                composeInitialText = ""
                viewModel.refresh(true)
            }
        )
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
private fun PostCard(
    post: ThreadPost,
    boardId: String,
    threadNumber: Int,
    allowCopyLink: Boolean,
    onReply: () -> Unit,
    onReplyWithQuote: () -> Unit,
    mediaRepository: MediaRepository,
    mediaIndicesByPost: Map<Int, Map<String, Int>>,
    isOwnPost: Boolean,
    isReplyToOwnPost: Boolean,
    filtered: Boolean,
    onAllowPost: () -> Unit,
    hideMediaInFeed: Boolean,
    expandMedia: Boolean,
    showMediaExt: Boolean,
    showMediaSize: Boolean,
    videoInline: Boolean,
    readingDensity: Int,
    replyCount: Int,
    onReplies: () -> Unit,
    onNavigateToPost: (Int) -> Unit,
    onOpenMedia: (Int) -> Unit,
    onSaveMedia: (app.chan24.android.domain.MediaAttachment, Int) -> Unit,
    onSaveMediaToGallery: (app.chan24.android.domain.MediaAttachment, Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val metrics = LocalReaderMetrics.current
    val clipboard = LocalClipboardManager.current
    val postContext = androidx.compose.ui.platform.LocalContext.current
    var postMenuExpanded by remember(post.number) { mutableStateOf(false) }
    val postLink = remember(boardId, threadNumber, post.number) {
        PostWebLinkBuilder.url(boardId, threadNumber, post.number)
    }
    var spoilersRevealed by remember(post.number) { mutableStateOf(false) }
    val hasSpoilers = remember(post.html) {
        post.html.contains("spoiler", ignoreCase = true)
    }
    val currentNavigate = rememberUpdatedState(onNavigateToPost)
    val richText by produceState(
        AnnotatedString(post.plainText),
        post.html,
        post.plainText,
        spoilersRevealed,
        colors
    ) {
        val navigate = currentNavigate
        val html = post.html.ifBlank { post.plainText }
        val quoteColor = colors.tertiary
        val linkColor = colors.primary
        val normalColor = colors.onSurface
        val spoilerBackground = colors.onSurface.copy(alpha = 0.12f).compositeOver(colors.surface)
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            ThreadMarkupParser.parse(
                html,
                quoteColor = quoteColor,
                linkColor = linkColor,
                normalColor = normalColor,
                spoilerBackground = spoilerBackground,
                revealSpoilers = spoilersRevealed,
                onReplyLink = { number -> navigate.value(number) }
            )
        }
    }

    // References already present in the server HTML are rendered as part of the post body.
    // Show only references omitted from HTML, and place them before attachments/body.
    val visibleReferences = remember(post.references, richText.text) {
        RenderedPostReferences.missing(post.references, richText.text)
    }

    val mediaIndexByPath = mediaIndicesByPost[post.number].orEmpty()

    val readerStyle = LocalReaderStyle.current
    val postPalette = LocalReaderPostPalette.current
    val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
    val densityDelta = when (readingDensity) { 0 -> -2; 2 -> 3; else -> 0 }
    val cardPadding = if (readerStyle == ReaderStyle.MODERN) {
        when (readingDensity) { 0 -> 7; 2 -> 14; else -> 10 }
    } else maxOf(5, metrics.cardPadding + densityDelta)
    val elementSpacing = if (readerStyle == ReaderStyle.MODERN) {
        when (readingDensity) { 0 -> 5; 2 -> 12; else -> 8 }
    } else maxOf(3, metrics.postElementSpacing + densityDelta)
    val cardColor = when {
        readerStyle == ReaderStyle.MODERN -> colors.surface
        classicStyle -> postPalette.opSurface
        post.isOriginalPost -> postPalette.opSurface
        else -> postPalette.replySurface
    }
    val cardShape = when {
        classicStyle -> androidx.compose.ui.graphics.RectangleShape
        readerStyle == ReaderStyle.MODERN -> androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        else -> MaterialTheme.shapes.medium
    }

    Surface(
        modifier = Modifier.fillMaxWidth().drawWithContent {
            drawContent()
            drawLine(
                color = postPalette.separator,
                start = androidx.compose.ui.geometry.Offset(0f, size.height),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )
        },
        shape = cardShape,
        color = cardColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            Modifier.padding(cardPadding.dp),
            verticalArrangement = Arrangement.spacedBy(elementSpacing.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        val badgeStyle = MaterialTheme.typography.labelMedium.copy(fontSize = metrics.metadataFontSize.sp, fontFamily = metrics.fontFamily, fontWeight = FontWeight.Bold)
                        Text("№ ${post.number}", style = badgeStyle.copy(fontWeight = FontWeight.Normal), color = colors.onSurfaceVariant)
                        if (post.isOriginalPost) Text("# OP", style = badgeStyle, color = colors.tertiary)
                        if (isOwnPost) Text("# Вы", style = badgeStyle, color = colors.primary)
                        if (isReplyToOwnPost) Text("→ вам", style = badgeStyle, color = colors.secondary)
                    }
                }
                if (readingDensity != 0) Text(
                    formatPostDate(post, metrics.relativeTime, metrics.dateUS),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.metadataFontSize.sp,
                        fontFamily = metrics.fontFamily
                    ),
                    color = colors.onSurfaceVariant
                )
                Box {
                    IconButton(onClick = { postMenuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Действия с постом")
                    }
                    ModernDropdownMenu(expanded = postMenuExpanded, onDismissRequest = { postMenuExpanded = false }) {
                        ModernDropdownMenuItem(text = { Text("Ответить") }, onClick = {
                            postMenuExpanded = false
                            onReply()
                        })
                        ModernDropdownMenuItem(text = { Text("Ответить с цитатой") }, onClick = {
                            postMenuExpanded = false
                            onReplyWithQuote()
                        })
                        ModernDropdownMenuItem(text = { Text("Копировать") }, onClick = {
                            postMenuExpanded = false
                            clipboard.setText(AnnotatedString(
                                listOf(post.subject, post.plainText).filter { it.isNotBlank() }.joinToString("\n")
                            ))
                        })

                        if (allowCopyLink && postLink != null) {
                            ModernDropdownMenuItem(text = { Text("Скопировать ссылку на пост") }, onClick = {
                                postMenuExpanded = false
                                clipboard.setText(AnnotatedString(postLink))
                            })
                        }
                        post.files.forEachIndexed { i, file ->
                            ModernDropdownMenuItem(text = { Text(if (post.files.size > 1) "Сохранить файл ${i + 1} в приложении" else "Сохранить в приложении") }, onClick = {
                                postMenuExpanded = false
                                onSaveMedia(file, post.number)
                            })
                            if (file.kind in setOf(MediaKind.IMAGE, MediaKind.GIF, MediaKind.VIDEO, MediaKind.VLC)) {
                                ModernDropdownMenuItem(text = { Text(if (post.files.size > 1) "Файл ${i + 1} в галерею телефона" else "Сохранить в галерею телефона") }, onClick = {
                                    postMenuExpanded = false
                                    onSaveMediaToGallery(file, post.number)
                                })
                            }
                        }
                        if (filtered) {
                            ModernDropdownMenuItem(text = { Text("Не скрывать этот пост") }, onClick = {
                                postMenuExpanded = false
                                onAllowPost()
                            })
                        }
                    }
                }
            }
            val flagEmoji = remember(post.countryCode) { countryFlagEmoji(post.countryCode) }
            val showRemoteIcons = remember(postContext) { !postContext.getSharedPreferences("app-settings", 0).getBoolean("paranoia", false) }
            val flagUrl = post.flagPath?.takeIf { showRemoteIcons }?.let { if (it.startsWith("http")) it else "https://2ch.su" + (if (it.startsWith("/")) it else "/$it") }
            val iconUrl = post.iconPath?.takeIf { showRemoteIcons && post.flagPath == null }?.let { if (it.startsWith("http")) it else "https://2ch.su" + (if (it.startsWith("/")) it else "/$it") }
            val metaParts = listOfNotNull(
                post.displayName,
                post.trip,
                post.posterId?.let { "ID: $it" },
                post.boardFlagName ?: post.boardFlagCode,
                post.capcode?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
            )
            if (metaParts.isNotEmpty() || flagUrl != null || iconUrl != null || flagEmoji != null || post.countryName != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    if (flagUrl != null) {
                        coil3.compose.AsyncImage(model = flagUrl, contentDescription = post.countryName ?: "Флаг страны", modifier = Modifier.size(width = 18.dp, height = 13.dp))
                    } else if (flagEmoji != null) {
                        Text(flagEmoji, fontSize = metrics.metadataFontSize.sp)
                    } else if (post.countryName != null) {
                        Text(post.countryName, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    if (iconUrl != null) {
                        coil3.compose.AsyncImage(model = iconUrl, contentDescription = "Значок автора", modifier = Modifier.size(18.dp))
                    }
                    if (metaParts.isNotEmpty()) Text(
                        metaParts.joinToString("  ·  "),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = metrics.metadataFontSize.sp,
                            fontFamily = metrics.fontFamily
                        ),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            if (post.subject.isNotBlank()) {
                Text(post.subject, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (post.files.isNotEmpty() && !hideMediaInFeed) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    post.files.forEach { file ->
                        val isStill = file.kind == MediaKind.IMAGE || file.kind == MediaKind.GIF
                        val hasPreview = file.thumbnail.isNotBlank() && file.kind != MediaKind.AUDIO
                        val mediaIndex = mediaIndexByPath[file.path] ?: -1
                        if (videoInline && file.kind == MediaKind.VIDEO) {
                            Box(Modifier.fillMaxWidth()) {
                                ThreadInlineMediaPlayer(
                                    boardId, file, mediaRepository,
                                    onOpenFullScreen = { if (mediaIndex >= 0) onOpenMedia(mediaIndex) }
                                )
                            }
                        } else {
                            val tile = metrics.thumbSize
                            Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))) {
                                if (isStill || hasPreview) {
                                    MediaThumbnail(
                                        boardId, file, mediaRepository,
                                        expanded = expandMedia,
                                        thumbSize = tile,
                                        blur = metrics.blurThumbs,
                                        square = !expandMedia
                                    ) { if (mediaIndex >= 0) onOpenMedia(mediaIndex) }
                                } else {
                                    Surface(
                                        modifier = Modifier.size(tile.dp).clickable { if (mediaIndex >= 0) onOpenMedia(mediaIndex) },
                                        color = colors.surfaceVariant
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, contentDescription = file.kind.name)
                                        }
                                    }
                                }
                                val badge = when (file.kind) {
                                    MediaKind.VIDEO, MediaKind.VLC, MediaKind.AUDIO -> "▶" + if (file.duration.isNotBlank()) " ${file.duration}" else ""
                                    MediaKind.GIF -> "GIF"
                                    else -> null
                                }
                                if (badge != null) {
                                    Text(
                                        badge,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f), androidx.compose.foundation.shape.CircleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                                val caption = listOfNotNull(
                                    if (showMediaExt) file.extension.uppercase().ifBlank { null } else null,
                                    if (showMediaSize && file.sizeKb > 0) "${file.sizeKb} КБ" else null
                                ).joinToString(" · ")
                                if (caption.isNotEmpty()) {
                                    Text(
                                        caption,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f), androidx.compose.foundation.shape.CircleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (visibleReferences.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleReferences.forEach { number ->
                        TextButton(
                            onClick = { onNavigateToPost(number) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text(">>$number") }
                    }
                }
            }
            if (richText.isNotEmpty()) {
                SelectionContainer {
                    Text(
                        richText,
                        modifier = if (hasSpoilers && !spoilersRevealed) Modifier.clickable { spoilersRevealed = true } else Modifier,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = metrics.postFontSize.sp,
                            fontFamily = metrics.fontFamily,
                            fontWeight = if (metrics.lightFont) FontWeight.Light else FontWeight.Normal
                        )
                    )
                }
            }
            if (hasSpoilers) {
                TextButton(onClick = { spoilersRevealed = !spoilersRevealed }) {
                    Text(if (spoilersRevealed) "Скрыть спойлеры" else "Показать спойлеры")
                }
            }
            if (metrics.showReactions && !boardId.startsWith("4:") && (post.likes != null || post.dislikes != null)) {
                PostReactions(boardId, post, metrics.metadataFontSize)
            }
            if (filtered) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Скрыт фильтром", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    TextButton(onClick = onAllowPost) { Text("Не скрывать") }
                }
            }
            if (replyCount > 0) {
                TextButton(
                    onClick = onReplies,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text(replyCountLabel(replyCount)) }
            }
        }
    }
}

@Composable
internal fun MediaThumbnail(
    boardId: String,
    file: app.chan24.android.domain.MediaAttachment,
    repository: MediaRepository,
    expanded: Boolean,
    thumbSize: Int,
    blur: Boolean,
    square: Boolean = false,
    fillBounds: Boolean = false,
    crop: Boolean = false,
    onClick: () -> Unit
) {
    val isVideo = isVideoMedia(file.kind, file.extension)
    val imagePath = file.thumbnail.ifBlank { file.path }
    val displaySize = if (fillBounds) maxOf(thumbSize, 640) else if (expanded) maxOf(thumbSize, 320) else thumbSize
    val maxDimensionPx = with(LocalDensity.current) { displaySize.dp.roundToPx() }
    val cacheKey = if (isVideo && file.thumbnail.isBlank()) {
        "video:$boardId:${file.path}:$maxDimensionPx"
    } else {
        "image:$boardId:$imagePath:$maxDimensionPx"
    }
    val bitmap by produceState<android.graphics.Bitmap?>(null, cacheKey, repository) {
        val cached = MediaPreviewBitmapCache.get(cacheKey)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = try {
            val decoded = if (isVideo) {
                if (file.thumbnail.isBlank()) {
                    val localFile = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        repository.localOriginalFile(boardId, file.path)
                    }
                    if (localFile != null) {
                        withContext(kotlinx.coroutines.Dispatchers.IO) {
                            VideoPosterFactory.create(localFile, maxDimensionPx)
                        }
                    } else {
                        repository.loadOriginal(boardId, file.path).let { bytes ->
                            withContext(kotlinx.coroutines.Dispatchers.IO) {
                                VideoPosterFactory.create(bytes, maxDimensionPx)
                            }
                        }
                    }
                } else {
                    val thumbnailBytes = try {
                        repository.loadThumbnail(boardId, imagePath)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    val thumbnailBitmap = thumbnailBytes?.let { bytes ->
                        withContext(kotlinx.coroutines.Dispatchers.Default) {
                            decodeThumbnail(bytes, maxDimensionPx)
                        }
                    }
                    thumbnailBitmap ?: repository.loadOriginal(boardId, file.path).let { bytes ->
                        withContext(kotlinx.coroutines.Dispatchers.IO) {
                            VideoPosterFactory.create(bytes, maxDimensionPx)
                        }
                    }
                }
            } else {
                val bytes = repository.loadThumbnail(boardId, imagePath)
                withContext(kotlinx.coroutines.Dispatchers.Default) {
                    decodeThumbnail(bytes, maxDimensionPx)
                }
            }
            decoded?.also { MediaPreviewBitmapCache.put(cacheKey, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = file.name,
            modifier = (when {
                fillBounds -> Modifier.fillMaxSize()
                square -> Modifier.size(displaySize.dp)
                else -> Modifier.sizeIn(maxWidth = displaySize.dp, maxHeight = displaySize.dp)
            }).then(if (blur) Modifier.blur(14.dp) else Modifier)
                .clickable(onClick = onClick),
            contentScale = if (crop || square) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit
        )
    } else {
        Surface(
            modifier = (if (fillBounds) Modifier.fillMaxSize() else Modifier.size(displaySize.dp))
                .clickable(onClick = onClick),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(if (isVideo) "Видео" else if (file.kind == MediaKind.AUDIO || file.kind == MediaKind.VLC) "Аудио" else "Миниатюра", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}



private fun formatPostDate(post: ThreadPost, relative: Boolean, dateUS: Boolean): String {
    if (post.timestamp <= 0L) return post.date
    val millis = if (post.timestamp < 10_000_000_000L) post.timestamp * 1000L else post.timestamp
    if (relative) {
        return android.text.format.DateUtils.getRelativeTimeSpanString(
            millis, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }
    val pattern = if (dateUS) "MM/dd/yyyy, h:mm a" else "dd.MM.yyyy, HH:mm"
    return SimpleDateFormat(pattern, if (dateUS) Locale.US else Locale.getDefault()).format(Date(millis))
}

private fun decodeThumbnail(bytes: ByteArray, maxDimensionPx: Int): android.graphics.Bitmap? {
    if (maxDimensionPx <= 0 || bytes.isEmpty()) return null
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimensionPx * 2 ||
        bounds.outHeight / sampleSize > maxDimensionPx * 2
    ) {
        sampleSize *= 2
    }
    val options = android.graphics.BitmapFactory.Options().apply {
        inJustDecodeBounds = false
        inSampleSize = sampleSize
        inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
    }
    return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}


private fun formatArchiveBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes Б"
    bytes < 1024L * 1024L -> String.format("%.1f КБ", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format("%.1f МБ", bytes / (1024.0 * 1024.0))
    else -> String.format("%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
}

/** Two-letter ISO country code to a flag emoji (regional indicators); null for XX or invalid codes. */
internal fun countryFlagEmoji(code: String?): String? {
    val value = code?.trim().orEmpty()
    if (value.length != 2 || value.equals("XX", ignoreCase = true)) return null
    if (!value.all { it in 'A'..'Z' || it in 'a'..'z' }) return null
    val upper = value.uppercase()
    return String(Character.toChars(0x1F1E6 + (upper[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (upper[1] - 'A')))
}


private data class ReaderBaseData(
    val hiddenPostIds: Set<Int>,
    val postLookup: ThreadPostLookup
)

/** 2ch reactions: shown only where the server returns counters; the chosen side is kept locally to block repeat votes (iOS PostReactions). */
@Composable
private fun PostReactions(boardId: String, post: ThreadPost, fontSize: Float) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { context.getSharedPreferences("reaction-votes", android.content.Context.MODE_PRIVATE) }
    val api = remember { sharedVoteApi(context) }
    val key = "$boardId/${post.number}"
    val paranoia = context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE).getBoolean("paranoia", false)
    var likes by remember(key, post.likes) { mutableIntStateOf((post.likes ?: 0).coerceAtLeast(0)) }
    var dislikes by remember(key, post.dislikes) { mutableIntStateOf((post.dislikes ?: 0).coerceAtLeast(0)) }
    var voted by remember(key) { mutableStateOf(store.getString(key, null)) }
    var pending by remember(key) { mutableStateOf(false) }
    var notice by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun send(side: String) {
        if (pending || voted != null) return
        pending = true; notice = null
        scope.launch {
            try {
                when (val result = api.vote(boardId, post.number, side == "dislike")) {
                    is app.chan24.android.data.PostingApi.VoteResult.Accepted -> {
                        voted = side
                        if (!paranoia) store.edit().putString(key, side).apply()
                        if (side == "like") likes++ else dislikes++
                    }
                    is app.chan24.android.data.PostingApi.VoteResult.AlreadyVoted -> {
                        voted = "unknown"
                        if (!paranoia) store.edit().putString(key, "unknown").apply()
                        notice = "Голос уже был учтён сервером."
                    }
                    is app.chan24.android.data.PostingApi.VoteResult.Rejected -> notice = result.message
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice = error.message ?: "Не удалось отправить голос."
            } finally { pending = false }
        }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("like" to likes, "dislike" to dislikes).forEach { (side, count) ->
                val tint = when {
                    voted == side && side == "like" -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
                    voted == side -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    Modifier.clickable(enabled = !pending && voted == null) { send(side) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (side == "like") androidx.compose.material.icons.Icons.Filled.ThumbUp else androidx.compose.material.icons.Icons.Filled.ThumbDown,
                        contentDescription = if (side == "like") "Нравится" else "Не нравится",
                        tint = tint, modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(count.toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = fontSize.sp), color = tint)
                }
            }
            if (pending) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
        }
        notice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Volatile private var voteApiInstance: app.chan24.android.data.PostingApi? = null
/** One OkHttp client for all reaction buttons instead of one per post card. */
private fun sharedVoteApi(context: android.content.Context): app.chan24.android.data.PostingApi =
    voteApiInstance ?: app.chan24.android.data.PostingApi(context.applicationContext).also { voteApiInstance = it }
