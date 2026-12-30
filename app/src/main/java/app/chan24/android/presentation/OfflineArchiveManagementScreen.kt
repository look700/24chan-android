package app.chan24.android.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert

import androidx.compose.material.icons.automirrored.filled.ArrowBack

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chan24.android.data.OfflineArchiveEntry
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OfflineArchiveManagementScreen(
    archiveStore: OfflineArchiveStore,
    downloadManager: OfflineDownloadManager,
    onBack: () -> Unit,
    onOpenThread: (String, Int, String) -> Unit,
    showTopBar: Boolean = true,
    searchQuery: String? = null
) {
    val archives by archiveStore.entries.collectAsStateWithLifecycle()
    val folders by archiveStore.folders.collectAsStateWithLifecycle()
    val jobs by downloadManager.jobs.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var folderFilter by rememberSaveable { mutableStateOf("all") }
    var folderMenuExpanded by remember { mutableStateOf(false) }
    var folderDialog by remember { mutableStateOf<String?>(null) }
    var folderName by remember { mutableStateOf("") }
    var editingFolderId by remember { mutableStateOf<String?>(null) }
    var folderError by remember { mutableStateOf<String?>(null) }
    var moveFolderDialog by remember { mutableStateOf(false) }
    val effectiveQuery = searchQuery ?: query
    var selectedBoard by rememberSaveable { mutableStateOf("all") }
    var boardMenu by remember { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember { mutableStateOf<OfflineArchiveEntry?>(null) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var actionsMenuExpanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val archiveListState = rememberLazyListState()
    val context = LocalContext.current
    val boards = remember(archives,jobs) { (archives.map { it.boardId } + jobs.map { it.boardId }).distinct().sorted() }
    val filteredArchives = remember(archives,effectiveQuery,selectedBoard,folderFilter) {
        archives.filter { entry ->
            (selectedBoard=="all" || entry.boardId==selectedBoard) &&
                (folderFilter=="all" || (entry.folderId ?: "root")==folderFilter) &&
                (effectiveQuery.isBlank() || entry.title.contains(effectiveQuery,true) || entry.boardId.contains(effectiveQuery,true) ||
                    entry.threadNumber.toString().contains(effectiveQuery))
        }.sortedByDescending { it.archivedAt }
    }
    val filteredJobs = remember(jobs,effectiveQuery,selectedBoard) {
        jobs.filter { job ->
            (selectedBoard=="all" || job.boardId==selectedBoard) &&
                (effectiveQuery.isBlank() || job.title.contains(effectiveQuery,true) || job.boardId.contains(effectiveQuery,true) ||
                    job.threadNumber.toString().contains(effectiveQuery))
        }.sortedBy { it.startedAt }
    }
    val selectedEntries = filteredArchives.filter { it.id in selectedIds }
    val archiveBytes = archives.sumOf { it.totalBytes }
    val missingFilesCount = archives.sumOf { it.missingFiles }
    val missingThreadsCount = archives.count { it.missingThread }
    val freeBytes = remember(archives) { context.filesDir.usableSpace }

    LaunchedEffect(archiveStore) { archiveStore.reconcile() }
    LaunchedEffect(archives) {
        selectedIds = selectedIds.intersect(archives.mapTo(mutableSetOf()) { it.id })
    }
    LaunchedEffect(effectiveQuery, selectedBoard, folderFilter) {
        selectionMode = false
        selectedIds = emptySet()
    }

    Scaffold(topBar = { if (showTopBar) {
        CenterAlignedTopAppBar(
            title = {
                if (showTopBar) Column {
                    Text("Скачанные треды",fontWeight=FontWeight.SemiBold)
                    Text("${archives.size} архивов · ${jobs.size} загрузок",style=MaterialTheme.typography.labelSmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { if (showTopBar) IconButton(onClick = onBack) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") } },
            actions = {
                ArchiveActionsMenu(
                    expanded = actionsMenuExpanded,
                    onExpandedChange = { actionsMenuExpanded = it },
                    selectionMode = selectionMode,
                    selectedCount = selectedIds.size,
                    hasArchives = archives.isNotEmpty() || jobs.isNotEmpty(),
                    busy = busy,
                    onDeleteSelected = { confirmDeleteSelected = true },
                    onToggleSelection = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds = emptySet()
                    },
                    onClearAll = { confirmClearAll = true }
                )
            }
        )
    } }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (!showTopBar) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Скачанные треды", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ArchiveActionsMenu(
                    expanded = actionsMenuExpanded,
                    onExpandedChange = { actionsMenuExpanded = it },
                    selectionMode = selectionMode,
                    selectedCount = selectedIds.size,
                    hasArchives = archives.isNotEmpty() || jobs.isNotEmpty(),
                    busy = busy,
                    onDeleteSelected = { confirmDeleteSelected = true },
                    onToggleSelection = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds = emptySet()
                    },
                    onClearAll = { confirmClearAll = true }
                )
            }
            if (searchQuery == null) OutlinedTextField(
                value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),
                singleLine=true,label={Text("Поиск по тредам и доскам")}
            )
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Доска",style=MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                Box {
                    TextButton(onClick={boardMenu=true}) { Text(if(selectedBoard=="all") "Все доски" else "/$selectedBoard/") }
                    ModernDropdownMenu(expanded=boardMenu,onDismissRequest={boardMenu=false}) {
                        ModernDropdownMenuItem(text={Text("Все доски")},onClick={selectedBoard="all";boardMenu=false})
                        boards.forEach { board ->
                            ModernDropdownMenuItem(text={Text("/"+board.removePrefix("4:")+"/"+if(board.startsWith("4:")) " · 4chan" else "")},
                                onClick={selectedBoard=board;boardMenu=false})
                        }
                    }
                }
                Box {
                    TextButton(onClick={folderMenuExpanded=true}) {
                        Text(when(folderFilter) {
                            "all" -> "Все папки"
                            "root" -> "Без папки"
                            else -> folders.firstOrNull { it.id==folderFilter }?.name ?: "Все папки"
                        })
                    }
                    ModernDropdownMenu(expanded=folderMenuExpanded,onDismissRequest={folderMenuExpanded=false}) {
                        ModernDropdownMenuItem(text={Text(if(folderFilter=="all") "✓ Все папки" else "Все папки")},
                            onClick={folderFilter="all";folderMenuExpanded=false})
                        ModernDropdownMenuItem(text={Text(if(folderFilter=="root") "✓ Без папки" else "Без папки")},
                            onClick={folderFilter="root";folderMenuExpanded=false})
                        folders.forEach { folder ->
                            ModernDropdownMenuItem(text={Text(if(folderFilter==folder.id) "✓ ${folder.name}" else folder.name)},
                                onClick={folderFilter=folder.id;folderMenuExpanded=false})
                        }
                        HorizontalDivider()
                        ModernDropdownMenuItem(text={Text("Создать папку")},onClick={
                            folderName="";editingFolderId=null;folderError=null
                            folderDialog="create";folderMenuExpanded=false
                        })
                        folders.firstOrNull { it.id==folderFilter }?.let { folder ->
                            ModernDropdownMenuItem(text={Text("Переименовать папку")},onClick={
                                folderName=folder.name;editingFolderId=folder.id;folderError=null
                                folderDialog="rename";folderMenuExpanded=false
                            })
                            ModernDropdownMenuItem(text={Text("Удалить папку")},onClick={
                                editingFolderId=folder.id;folderDialog="delete";folderMenuExpanded=false
                            })
                        }
                    }
                }
                if(selectionMode && selectedIds.isNotEmpty()) {
                    TextButton(onClick={moveFolderDialog=true}) { Text("В папку (${selectedIds.size})") }
                }
                TextButton(onClick={scope.launch { busy=true; try { archiveStore.reconcile() } finally { busy=false } }},enabled=!busy) {
                    Text(if(busy) "Проверяю…" else "Проверить")
                }
            }
            if(filteredJobs.isNotEmpty()) {
                Text("Загрузка",Modifier.padding(start=16.dp,top=8.dp,bottom=4.dp),style=MaterialTheme.typography.titleSmall)
                LazyColumn(Modifier.heightIn(max=300.dp),contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(filteredJobs,key={ "job:"+it.id }) { job ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text(job.title.ifBlank { "Тред №${job.threadNumber}" },Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                                    Text(if(job.isCancelling) "Отмена…" else if(job.isPaused) "Пауза" else if(job.error!=null) "Ошибка" else "${(job.fraction*100).toInt()}%")
                                }
                                Text("/"+job.boardId.removePrefix("4:")+"/ · №"+job.threadNumber,style=MaterialTheme.typography.labelSmall)
                                if(job.error!=null) Text(job.error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                                else {
                                    LinearProgressIndicator(progress={job.fraction},modifier=Modifier.fillMaxWidth())
                                    Text("${job.completedFiles} из ${job.totalFiles} файлов · ${formatArchiveBytes(job.bytesDownloaded)} / ${formatArchiveBytes(job.expectedBytes)}"+
                                        (job.currentFileName?.let { " · "+it } ?: ""),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    if(job.error!=null) TextButton(onClick={downloadManager.retry(job.id)}) { Text("Повторить") }
                                    else if(job.isPaused) TextButton(onClick={downloadManager.resume(job.id)}) { Text("Продолжить") }
                                    else TextButton(onClick={downloadManager.pause(job.id)},enabled=!job.isCancelling) { Text("Пауза") }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick={downloadManager.cancel(job.id)},enabled=!job.isCancelling) { Text("Отмена") }
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Сохранённые треды", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${archives.size} тредов · ${formatArchiveBytes(archiveBytes)} · свободно ${formatArchiveBytes(freeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (missingThreadsCount > 0) {
                    Text("Нет локальной копии треда: $missingThreadsCount · можно восстановить",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                if (missingFilesCount > 0) {
                    Text("Не хватает вложений: $missingFilesCount · можно дозагрузить",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                } else if (archives.isNotEmpty() && missingThreadsCount == 0) {
                    Text("Все сохранённые вложения на месте",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
                if (freeBytes < 512L * 1024L * 1024L) {
                    Text("На устройстве мало свободного места. Большие треды могут сохраниться не полностью.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if(filteredArchives.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp),contentAlignment=Alignment.Center) {
                    Text(if(archives.isEmpty() && jobs.isEmpty()) "Скачанных тредов пока нет. Сохраняйте тред кнопкой офлайн-доступа в его меню."
                        else "По запросу ничего не найдено.",color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(state = archiveListState, modifier = Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(filteredArchives,key={it.id}) { entry ->
                        ElevatedCard(Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
                                } else {
                                    onOpenThread(entry.boardId, entry.threadNumber, entry.title)
                                }
                            },
                            onLongClick = {
                                selectionMode = true
                                selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
                            }
                        )) {
                            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    if(selectionMode) Checkbox(entry.id in selectedIds,{checked->selectedIds=if(checked) selectedIds+entry.id else selectedIds-entry.id})
                                    Column(Modifier.weight(1f)) {
                                        Text(entry.title.ifBlank { "Тред №${entry.threadNumber}" },fontWeight=FontWeight.SemiBold)
                                        Text("/"+entry.boardId.removePrefix("4:")+"/ · №${entry.threadNumber} · ${entry.postCount} постов · ${entry.mediaCount} файлов",
                                            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(formatArchiveBytes(entry.totalBytes),style=MaterialTheme.typography.labelMedium)
                                }
                                Text(
                                    when {
                                        entry.missingThread -> "Нет локальной копии треда"
                                        entry.missingFiles > 0 -> "Неполные вложения: ${entry.missingFiles}"
                                        else -> "Готов к офлайн-чтению"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.missingThread || entry.missingFiles > 0)
                                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                )
                                entry.folderId?.let { folderId ->
                                    folders.firstOrNull { it.id==folderId }?.let { folder ->
                                        Text("Папка: ${folder.name}",style=MaterialTheme.typography.labelSmall,
                                            color=MaterialTheme.colorScheme.primary)
                                    }
                                }
                                if(!selectionMode) Row(verticalAlignment=Alignment.CenterVertically) {
                                    if (entry.missingThread || entry.missingFiles > 0) {
                                        TextButton(
                                            onClick = { downloadManager.start(entry.boardId, entry.threadNumber, entry.title) },
                                            enabled = jobs.none { it.id == entry.id }
                                        ) { Text("Дозагрузить") }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick={pendingDelete=entry}) { Text("Удалить") }
                                }
                            }
                        }
                    }
                }
                FastScrollArrows(archiveListState)
                }
            }
        }
    }
    folderDialog?.let { mode ->
        AlertDialog(
            onDismissRequest={folderDialog=null;folderError=null},
            title={Text(if(mode=="create") "Новая папка" else if(mode=="rename") "Переименовать папку" else "Удалить папку?")},
            text={
                if(mode=="delete") Text("Треды останутся в офлайн-хранилище и будут перемещены в раздел «Без папки».")
                else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value=folderName,onValueChange={folderName=it.take(40)},
                        singleLine=true,label={Text("Название папки")})
                    folderError?.let { Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton={
                TextButton(onClick={
                    scope.launch {
                        try {
                            when(mode) {
                                "create" -> {
                                    val created=archiveStore.createFolder(folderName)
                                    folderFilter=created.id
                                }
                                "rename" -> editingFolderId?.let { archiveStore.renameFolder(it,folderName) }
                                "delete" -> editingFolderId?.let {
                                    archiveStore.deleteFolder(it)
                                    folderFilter="all"
                                }
                            }
                            folderDialog=null;folderError=null
                        } catch(error:Exception) {
                            folderError=error.message ?: "Не удалось выполнить операцию"
                        }
                    }
                }) { Text(if(mode=="delete") "Удалить папку" else "Сохранить") }
            },
            dismissButton={TextButton(onClick={folderDialog=null;folderError=null}) { Text("Отмена") }}
        )
    }
    if(moveFolderDialog) {
        AlertDialog(
            onDismissRequest={moveFolderDialog=false},
            title={Text("Переместить треды (${selectedIds.size})")},
            text={
                Column {
                    TextButton(onClick={
                        scope.launch { archiveStore.moveToFolder(selectedIds,null) }
                        moveFolderDialog=false
                    }) { Text("Без папки") }
                    folders.forEach { folder ->
                        TextButton(onClick={
                            scope.launch { archiveStore.moveToFolder(selectedIds,folder.id) }
                            moveFolderDialog=false
                        }) { Text(folder.name) }
                    }
                }
            },
            confirmButton={TextButton(onClick={moveFolderDialog=false}) { Text("Готово") }}
        )
    }
    pendingDelete?.let { entry ->
        AlertDialog(onDismissRequest={pendingDelete=null},title={Text("Удалить офлайн-копию?")},
            text={Text("Тред №${entry.threadNumber} и вложения, которые не используются другими архивами, будут удалены.")},
            confirmButton={TextButton(onClick={pendingDelete=null;scope.launch { downloadManager.removeArchive(entry) }}) { Text("Удалить") }},
            dismissButton={TextButton(onClick={pendingDelete=null}) { Text("Отмена") }})
    }
    if(confirmDeleteSelected) AlertDialog(onDismissRequest={confirmDeleteSelected=false},title={Text("Удалить выбранные архивы?")},
        text={Text("Будет удалено: ${selectedEntries.size}. Общие файлы, используемые другими архивами, сохранятся.")},
        confirmButton={TextButton(onClick={
            confirmDeleteSelected=false
            scope.launch { selectedEntries.forEach { downloadManager.removeArchive(it) }; selectedIds=emptySet(); selectionMode=false }
        }) { Text("Удалить") }},
        dismissButton={TextButton(onClick={confirmDeleteSelected=false}) { Text("Отмена") }})
    if(confirmClearAll) AlertDialog(onDismissRequest={confirmClearAll=false},title={Text("Удалить все офлайн-копии?")},
        text={Text("Все скачанные треды и текущие загрузки будут удалены. Сохранённые вручную файлы медиатеки не затрагиваются.")},
        confirmButton={TextButton(onClick={confirmClearAll=false;scope.launch { downloadManager.clearAll() }}) { Text("Удалить всё") }},
        dismissButton={TextButton(onClick={confirmClearAll=false}) { Text("Отмена") }})
}

private fun formatArchiveBytes(bytes:Long):String=when {
    bytes<1024L -> "$bytes Б"
    bytes<1024L*1024L -> String.format("%.1f КБ",bytes/1024.0)
    bytes<1024L*1024L*1024L -> String.format("%.1f МБ",bytes/(1024.0*1024.0))
    else -> String.format("%.2f ГБ",bytes/(1024.0*1024.0*1024.0))
}


@Composable
private fun ArchiveActionsMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    selectionMode: Boolean,
    selectedCount: Int,
    hasArchives: Boolean,
    busy: Boolean,
    onDeleteSelected: () -> Unit,
    onToggleSelection: () -> Unit,
    onClearAll: () -> Unit
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Действия с архивами")
        }
        ModernDropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            if (selectionMode && selectedCount > 0) {
                ModernDropdownMenuItem(
                    text = { Text("Удалить выбранные ($selectedCount)", color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        onExpandedChange(false)
                        onDeleteSelected()
                    }
                )
            }
            ModernDropdownMenuItem(
                text = { Text(if (selectionMode) "Готово" else "Выбрать") },
                onClick = {
                    onExpandedChange(false)
                    onToggleSelection()
                }
            )
            if (hasArchives) {
                HorizontalDivider()
                ModernDropdownMenuItem(
                    text = { Text("Удалить всё", color = MaterialTheme.colorScheme.error) },
                    enabled = !busy,
                    onClick = {
                        onExpandedChange(false)
                        onClearAll()
                    }
                )
            }
        }
    }
}
