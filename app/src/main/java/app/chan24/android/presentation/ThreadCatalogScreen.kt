package app.chan24.android.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.domain.CatalogSort
import app.chan24.android.data.ThreadLibraryStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadCatalogScreen(boardId: String, boardName: String, viewModel: ThreadCatalogViewModel, libraryStore: ThreadLibraryStore, onBack: () -> Unit, onOpenThread: (app.chan24.android.domain.CatalogThread) -> Unit, onPostCreated: (Int) -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val library by libraryStore.state.collectAsStateWithLifecycle()
    var search by rememberSaveable(boardId) { mutableStateOf("") }
    var composeVisible by rememberSaveable(boardId) { mutableStateOf(false) }
    val threads = remember(state.threads, state.sort, search) { viewModel.visibleThreads(search) }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(boardName, fontWeight = FontWeight.SemiBold)
                    Text("Каталог тредов · ${threads.size}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            actions = {
                TextButton(onClick = { composeVisible = true }) { Text("Новый тред") }
                TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Text("Обновить") }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text("Поиск по каталогу") },
                placeholder = { Text("Тема, текст или номер") }
            )
            ScrollableTabRow(selectedTabIndex = state.sort.ordinal, edgePadding = 12.dp) {
                CatalogSort.entries.forEach { sort ->
                    Tab(state.sort == sort, onClick = { viewModel.setSort(sort) }, text = { Text(sort.title) })
                }
            }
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
                threads.isEmpty() -> Text(
                    if (search.isBlank()) "В каталоге пока нет тредов" else "Ничего не найдено",
                    Modifier.fillMaxWidth().padding(32.dp)
                )
                else -> {
                    state.errorMessage?.let {
                        Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(threads, key = { it.id }) { thread ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable { onOpenThread(thread) }.padding(vertical = 5.dp)) {
                                    Text(thread.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (thread.comment.isNotBlank()) Text(
                                        thread.comment, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5,
                                        modifier = Modifier.padding(top = 5.dp))
                                    if (thread.attachments.isNotEmpty()) Text(
                                        thread.attachments.joinToString { it.name }, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(top = 5.dp))
                                    Text(buildString {
                                        append("№ ${thread.id}  ·  ${thread.postsCount} ответов  ·  ${thread.filesCount} файлов")
                                        if (thread.views > 0) append("  ·  ${thread.views} просмотров")
                                    }, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 7.dp))
                                }
                                val bookmarked = library.bookmarks.any { it.boardId == boardId && it.number == thread.id }
                                TextButton(onClick = { libraryStore.toggleBookmark(boardId, thread.id, thread.title) }) {
                                    Text(if (bookmarked) "★" else "☆")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }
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
