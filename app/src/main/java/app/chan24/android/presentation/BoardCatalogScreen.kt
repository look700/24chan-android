package app.chan24.android.presentation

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
import app.chan24.android.domain.Board
import app.chan24.android.domain.BoardService

private enum class BoardFilter { ALL, TWO_CHAN, FOUR_CHAN }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardCatalogScreen(viewModel: BoardCatalogViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(BoardFilter.ALL) }
    val visible = state.boards.filter { board ->
        val sourceMatches = when (filter) {
            BoardFilter.ALL -> true
            BoardFilter.TWO_CHAN -> board.service == BoardService.TWO_CHAN
            BoardFilter.FOUR_CHAN -> board.service == BoardService.FOUR_CHAN
        }
        val query = search.trim()
        sourceMatches && (query.isEmpty() || board.id.contains(query.trim('/'), true) ||
            board.name.contains(query, true) || board.category.contains(query, true))
    }

    Scaffold(topBar = {
        TopAppBar(title = {
            Column {
                Text("24chan", fontWeight = FontWeight.SemiBold)
                Text("Каталог досок", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, actions = {
            if (state.boards.isNotEmpty()) {
                Text(state.boards.size.toString(), Modifier.padding(horizontal = 8.dp))
            }
            TextButton(onClick = viewModel::refresh, enabled = !state.isLoading) {
                Text("Обновить")
            }
        })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text("Поиск досок") },
                placeholder = { Text("Название, раздел или ID") }
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filter == BoardFilter.ALL, { filter = BoardFilter.ALL }, label = { Text("Все") })
                FilterChip(filter == BoardFilter.TWO_CHAN, { filter = BoardFilter.TWO_CHAN }, label = { Text("Двач") })
                FilterChip(filter == BoardFilter.FOUR_CHAN, { filter = BoardFilter.FOUR_CHAN }, label = { Text("4chan") })
            }
            when {
                state.isLoading && state.boards.isEmpty() -> LoadingState()
                state.errorMessage != null && state.boards.isEmpty() ->
                    ErrorState(state.errorMessage, viewModel::refresh)
                visible.isEmpty() -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(if (search.isNotBlank()) "Ничего не найдено" else "Список досок пуст")
                }
                else -> {
                    state.errorMessage?.let {
                        Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        visible.groupBy { it.category }.forEach { (category, boards) ->
                            item(key = "header:$category") {
                                Text(category, Modifier.fillMaxWidth().padding(
                                    start = 16.dp, top = 18.dp, end = 16.dp, bottom = 6.dp
                                ), style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            }
                            items(boards, key = { it.id }) { BoardRow(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardRow(board: Board) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val title = if (board.service == BoardService.FOUR_CHAN) {
                "4chan /" + board.id.removePrefix("4:") + "/"
            } else "/${board.id}/"
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            if (board.isNsfw) Text("18+", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall)
        }
        Text(board.name, style = MaterialTheme.typography.bodyMedium)
        if (board.info.isNotBlank()) Text(board.info, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
