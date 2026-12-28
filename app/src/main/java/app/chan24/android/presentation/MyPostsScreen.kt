package app.chan24.android.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.MyPostEntry
import app.chan24.android.data.MyPostReplyEntry
import app.chan24.android.data.MyPostsStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyPostsScreen(store: MyPostsStore, onOpenPost: (String, Int, Int, String) -> Unit) {
    val state by store.state.collectAsStateWithLifecycle()
    val postsListState = rememberLazyListState()
    var search by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val filtered = remember(state.entries, search) {
        val q = search.trim()
        if (q.isEmpty()) state.entries else state.entries.filter {
            it.boardId.contains(q, true) || it.number.toString().contains(q) || it.threadNumber.toString().contains(q)
        }
    }
    LaunchedEffect(Unit) { store.reload() }
    Scaffold(topBar = {
        CenterAlignedTopAppBar(title = { Text("Мои посты") }, actions = {
            if (state.entries.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Очистить") }
        })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(12.dp), singleLine = true, label = { Text("Поиск по доске и номеру") })
            if (filtered.isEmpty()) {
                Text(if (state.entries.isEmpty()) "Своих постов пока нет. После успешной отправки они появятся здесь." else "Ничего не найдено.",
                    Modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Box(Modifier.fillMaxSize()) {
                LazyColumn(state = postsListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { entry ->
                    var actionsExpanded by remember(entry.id) { mutableStateOf(false) }
                    Card(Modifier.fillMaxWidth()) {
                        Box {
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { onOpenPost(entry.boardId, entry.threadNumber, entry.number, "Мой пост №" + entry.number) }
                                    .padding(12.dp).padding(end = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(entry.boardId, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text("Мой пост №" + entry.number, style = MaterialTheme.typography.titleMedium)
                                Text("Тред №" + entry.threadNumber, style = MaterialTheme.typography.bodySmall)
                            }
                            Box(Modifier.align(Alignment.TopEnd)) {
                                IconButton(onClick = { actionsExpanded = true }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = "Действия")
                                }
                                ModernDropdownMenu(expanded = actionsExpanded, onDismissRequest = { actionsExpanded = false }) {
                                    ModernDropdownMenuItem(text = { Text("Скопировать ссылку") }, onClick = {
                                        actionsExpanded = false
                                        copyLink(context, entry.boardId, entry.threadNumber, entry.number)
                                    })
                                    ModernDropdownMenuItem(text = { Text("Поделиться") }, onClick = {
                                        actionsExpanded = false
                                        shareLink(context, entry.boardId, entry.threadNumber, entry.number)
                                    })
                                    HorizontalDivider()
                                    ModernDropdownMenuItem(text = {
                                        Text("Убрать из списка", color = MaterialTheme.colorScheme.error)
                                    }, onClick = {
                                        actionsExpanded = false
                                        store.remove(entry)
                                    })
                                }
                            }
                        }
                    }
                }
                }
                FastScrollArrows(postsListState)
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Очистить свои посты?") },
        text = { Text("Будут удалены список своих постов и найденные ответы на них.") },
        confirmButton = { TextButton(onClick = { store.clear(); confirmClear = false }) { Text("Очистить") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Отмена") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyPostRepliesScreen(store: MyPostsStore, onOpenPost: (String, Int, Int, String) -> Unit) {
    val state by store.state.collectAsStateWithLifecycle()
    val repliesListState = rememberLazyListState()
    var search by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val filtered = remember(state.replies, search) {
        val q = search.trim()
        if (q.isEmpty()) state.replies else state.replies.filter {
            it.boardId.contains(q, true) || it.replyNumber.toString().contains(q) ||
                it.targetPostNumber.toString().contains(q) || it.threadNumber.toString().contains(q)
        }
    }
    LaunchedEffect(Unit) { store.reload() }
    Scaffold(topBar = {
        CenterAlignedTopAppBar(title = { Text("Ответы на мои посты") }, actions = {
            if (state.replies.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Очистить") }
        })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(12.dp), singleLine = true, label = { Text("Поиск по доске и номерам") })
            if (filtered.isEmpty()) {
                Text(if (state.replies.isEmpty()) "Ответов пока нет. Они обнаруживаются при открытии тредов со своими постами." else "Ничего не найдено.",
                    Modifier.fillMaxWidth().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Box(Modifier.fillMaxSize()) {
                LazyColumn(state = repliesListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { entry ->
                    var actionsExpanded by remember(entry.id) { mutableStateOf(false) }
                    Card(Modifier.fillMaxWidth()) {
                        Box {
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        onOpenPost(entry.boardId, entry.threadNumber, entry.replyNumber, "Ответ №" + entry.replyNumber)
                                    }
                                    .padding(12.dp).padding(end = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(entry.boardId, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text("Ответ №" + entry.replyNumber + " на мой пост №" + entry.targetPostNumber, style = MaterialTheme.typography.titleSmall)
                                Text(if (entry.timestamp > 0) DateUtils.getRelativeTimeSpanString(
                                    entry.timestamp * 1000, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
                                ).toString() else "Дата неизвестна", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        onClick = { onOpenPost(entry.boardId, entry.threadNumber, entry.targetPostNumber, "Мой пост №" + entry.targetPostNumber) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) { Text("Мой пост") }
                                }
                            }
                            Box(Modifier.align(Alignment.TopEnd)) {
                                IconButton(onClick = { actionsExpanded = true }, modifier = Modifier.size(40.dp)) {
                                    Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = "Действия")
                                }
                                ModernDropdownMenu(expanded = actionsExpanded, onDismissRequest = { actionsExpanded = false }) {
                                    ModernDropdownMenuItem(text = { Text("Скопировать ссылку на ответ") }, onClick = {
                                        actionsExpanded = false
                                        copyLink(context, entry.boardId, entry.threadNumber, entry.replyNumber)
                                    })
                                    ModernDropdownMenuItem(text = { Text("Поделиться ответом") }, onClick = {
                                        actionsExpanded = false
                                        shareLink(context, entry.boardId, entry.threadNumber, entry.replyNumber)
                                    })
                                    ModernDropdownMenuItem(text = { Text("Скопировать ссылку на мой пост") }, onClick = {
                                        actionsExpanded = false
                                        copyLink(context, entry.boardId, entry.threadNumber, entry.targetPostNumber)
                                    })
                                    HorizontalDivider()
                                    ModernDropdownMenuItem(text = {
                                        Text("Убрать ответ", color = MaterialTheme.colorScheme.error)
                                    }, onClick = {
                                        actionsExpanded = false
                                        store.removeReply(entry)
                                    })
                                }
                            }
                        }
                    }
                }
                }
                FastScrollArrows(repliesListState)
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Очистить ответы?") },
        text = { Text("Список найденных ответов будет очищен, свои посты останутся.") },
        confirmButton = { TextButton(onClick = { store.clearReplies(); confirmClear = false }) { Text("Очистить") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Отмена") } }
    )
}

private fun copyLink(context: Context, boardId: String, threadNumber: Int, postNumber: Int) {
    val url = postUrl(boardId, threadNumber, postNumber) ?: return
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Ссылка на пост", url))
    Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
}
private fun shareLink(context: Context, boardId: String, threadNumber: Int, postNumber: Int) {
    val url = postUrl(boardId, threadNumber, postNumber) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, url) }
    context.startActivity(Intent.createChooser(intent, "Поделиться ссылкой"))
}
private fun postUrl(boardId: String, threadNumber: Int, postNumber: Int): String? {
    if (threadNumber <= 0 || postNumber <= 0) return null
    if (boardId.startsWith("4:")) {
        val board = boardId.removePrefix("4:")
        return if (board.matches(Regex("[a-zA-Z0-9]+"))) "https://boards.4chan.org/" + board + "/thread/" + threadNumber + "#p" + postNumber else null
    }
    return if (boardId.matches(Regex("[a-zA-Z0-9]+"))) "https://2ch.su/" + boardId + "/res/" + threadNumber + ".html#" + postNumber else null
}
