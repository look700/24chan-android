package app.chan24.android.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.ThreadCollectionsStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.ThreadCollection
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadCollectionsScreen(
    collectionsStore: ThreadCollectionsStore,
    threadLibraryStore: ThreadLibraryStore,
    onBack: () -> Unit,
    onOpenThread: (String, Int, String) -> Unit
) {
    val collections by collectionsStore.collections.collectAsStateWithLifecycle()
    val library by threadLibraryStore.state.collectAsStateWithLifecycle()
    val collectionsListState = rememberLazyListState()
    val threadsListState = rememberLazyListState()
    var selectedCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ThreadCollection?>(null) }
    var renameValue by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ThreadCollection?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var selectedBookmarkIds by remember { mutableStateOf(emptySet<String>()) }
    var pickerSearch by rememberSaveable { mutableStateOf("") }
    var validationMessage by remember { mutableStateOf<String?>(null) }

    val selectedCollection = collections.firstOrNull { it.id == selectedCollectionId }
    val query = search.trim()
    val visibleThreads = remember(selectedCollection, query) {
        selectedCollection?.threads.orEmpty().filter { thread ->
            query.isEmpty() || thread.title.contains(query, true) ||
                thread.boardId.contains(query, true) || thread.number.toString().contains(query)
        }
    }
    val availableBookmarks = remember(library.bookmarks, selectedCollection, pickerSearch) {
        val existing = selectedCollection?.threads?.mapTo(mutableSetOf()) { it.id }.orEmpty()
        val pickerQuery = pickerSearch.trim()
        library.bookmarks.filterNot { it.id in existing }.filter { bookmark ->
            pickerQuery.isEmpty() || bookmark.title.contains(pickerQuery, true) ||
                bookmark.boardId.contains(pickerQuery, true) || bookmark.number.toString().contains(pickerQuery)
        }
    }

    BackHandler(enabled = selectedCollectionId != null) {
        selectedCollectionId = null
        search = ""
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(selectedCollection?.name ?: "Подборки тредов", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (selectedCollection == null) "${collections.size} подборок"
                            else "${selectedCollection.threads.size} тредов",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = {
                        if (selectedCollectionId != null) {
                            selectedCollectionId = null
                            search = ""
                        } else onBack()
                    }) { Text("Назад") }
                },
                actions = {
                    if (selectedCollection == null) {
                        TextButton(onClick = { newName = ""; validationMessage = null; showCreate = true }) { Text("Создать") }
                    } else {
                        TextButton(onClick = { selectedBookmarkIds = emptySet(); pickerSearch = ""; showPicker = true }) { Text("Добавить") }
                    }
                }
            )
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 12.dp)) {
            if (selectedCollection == null) {
                if (collections.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Подборок пока нет", style = MaterialTheme.typography.titleMedium)
                        Text("Создайте подборку, чтобы собирать в ней нужные треды независимо от папок закладок.")
                        Button(onClick = { newName = ""; validationMessage = null; showCreate = true }) { Text("Создать подборку") }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(state = collectionsListState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(collections, key = { it.id }) { collection ->
                            var menuExpanded by remember(collection.id) { mutableStateOf(false) }
                            Row(
                                Modifier.fillMaxWidth().clickable { selectedCollectionId = collection.id; search = "" }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(collection.name, fontWeight = FontWeight.Medium)
                                    Text("${collection.threads.size} тредов · ${DateFormat.getDateInstance().format(Date(collection.createdAtEpochMillis))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "Действия")
                                    }
                                    ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                        ModernDropdownMenuItem(text = { Text("Переименовать") }, onClick = {
                                            menuExpanded = false
                                            renameTarget = collection
                                            renameValue = collection.name
                                            validationMessage = null
                                        })
                                        ModernDropdownMenuItem(text = {
                                            Text("Удалить подборку", color = MaterialTheme.colorScheme.error)
                                        }, onClick = {
                                            menuExpanded = false
                                            deleteTarget = collection
                                        })
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    FastScrollArrows(collectionsListState)
                    }
                }
            } else {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    singleLine = true,
                    label = { Text("Поиск в подборке") }
                )
                if (visibleThreads.isEmpty()) {
                    Text(
                        if (selectedCollection.threads.isEmpty()) "Подборка пуста. Добавьте треды из закладок или из меню открытого треда."
                        else "Ничего не найдено.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(state = threadsListState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(visibleThreads, key = { it.id }) { thread ->
                            var menuExpanded by remember(thread.id) { mutableStateOf(false) }
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    Modifier.weight(1f).clickable { onOpenThread(thread.boardId, thread.number, thread.title) }
                                        .padding(vertical = 2.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(thread.title.ifBlank { "Тред №${thread.number}" }, maxLines = 2)
                                    Text("/${thread.boardId.removePrefix("4:")}/ · № ${thread.number}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                                        Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = "Действия")
                                    }
                                    ModernDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                        ModernDropdownMenuItem(text = {
                                            Text("Убрать из подборки", color = MaterialTheme.colorScheme.error)
                                        }, onClick = {
                                            menuExpanded = false
                                            collectionsStore.removeThreads(selectedCollection.id, setOf(thread.id))
                                        })
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    FastScrollArrows(threadsListState)
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Новая подборка") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { OutlinedTextField(newName, { newName = it; validationMessage = null }, singleLine = true, label = { Text("Название") }); validationMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = {
                TextButton(onClick = {
                    if (collectionsStore.create(newName) != null) { showCreate = false; validationMessage = null }
                    else validationMessage = "Введите уникальное непустое название (до 40 символов)."
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Отмена") } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать подборку") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { OutlinedTextField(renameValue, { renameValue = it; validationMessage = null }, singleLine = true, label = { Text("Название") }); validationMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = {
                TextButton(onClick = {
                    if (collectionsStore.rename(target.id, renameValue)) { renameTarget = null; validationMessage = null }
                    else validationMessage = "Введите уникальное непустое название (до 40 символов)."
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Отмена") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить подборку?") },
            text = { Text("«${target.name}» и её список тредов будут удалены. Закладки, папки и сами треды не затрагиваются.") },
            confirmButton = {
                TextButton(onClick = { collectionsStore.delete(target.id); deleteTarget = null }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Отмена") } }
        )
    }

    if (showPicker && selectedCollection != null) {
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Добавить треды") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = pickerSearch,
                        onValueChange = { pickerSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Поиск по закладкам") }
                    )
                    if (availableBookmarks.isEmpty()) {
                        Text("Нет доступных закладок для добавления.")
                    } else {
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(availableBookmarks, key = { it.id }) { bookmark ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Checkbox(
                                        checked = bookmark.id in selectedBookmarkIds,
                                        onCheckedChange = { checked ->
                                            selectedBookmarkIds = if (checked) selectedBookmarkIds + bookmark.id else selectedBookmarkIds - bookmark.id
                                        }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(bookmark.title.ifBlank { "Тред №${bookmark.number}" }, maxLines = 2)
                                        Text("/${bookmark.boardId.removePrefix("4:")}/ · № ${bookmark.number}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        collectionsStore.addBookmarks(selectedCollection.id, library.bookmarks.filter { it.id in selectedBookmarkIds })
                        showPicker = false
                        selectedBookmarkIds = emptySet()
                    },
                    enabled = selectedBookmarkIds.isNotEmpty()
                ) { Text("Добавить") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Отмена") } }
        )
    }
}
