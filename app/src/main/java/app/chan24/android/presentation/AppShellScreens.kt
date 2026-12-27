package app.chan24.android.presentation

import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.chan24.android.data.AppNavigationStore
import app.chan24.android.data.BoardLibraryStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.PostingApi
import app.chan24.android.data.BackupManager
import app.chan24.android.data.BackupCodec
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.CombinedCatalogStore
import app.chan24.android.data.MyPostsStore
import app.chan24.android.data.SavedCatalogSearchStore
import app.chan24.android.data.ComposeDraftStore
import app.chan24.android.data.HttpClient
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import android.webkit.CookieManager
import android.webkit.WebStorage
import app.chan24.android.domain.AppTab

private data class SettingsEntry(val id: String, val title: String, val subtitle: String, val icon: String)

private val settingsEntries = listOf(
    SettingsEntry("appearance", "Темы и оформление", "Цветовая схема, шрифт и плотность интерфейса", "🎨"),
    SettingsEntry("catalog", "Каталоги", "Вид сетки, колонки, сортировка и обновление", "▦"),
    SettingsEntry("media", "Медиа и медиатека", "Просмотр, воспроизведение и параметры вложений", "▧"),
    SettingsEntry("navigation", "Вкладки и панели", "Порядок разделов, видимость и поведение навигации", "⇄"),
    SettingsEntry("reading", "Чтение", "Плотность постов, панели и автообновление", "☷"),
    SettingsEntry("filters", "Фильтры содержимого", "18+, скрытые слова и правила фильтрации", "▽"),
    SettingsEntry("privacy", "Приватность и поведение", "История, локальные данные и режим паранойи", "◉"),
    SettingsEntry("security", "Защита приложения", "Блокировка и защита данных", "▣"),
    SettingsEntry("storage", "Хранилище и очистка", "Кэш, архивы и сохранённые файлы", "▤"),
    SettingsEntry("backup", "Резервная копия", "Экспорт и восстановление настроек и данных", "↻"),
    SettingsEntry("posting", "Публикация постов", "Имена, сессии, черновики и вложения", "➤"),
    SettingsEntry("about", "Справка и сведения", "Помощь, версия и информация о приложении", "ⓘ")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHomeScreen(onOpenCategory: (String) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val entries = remember(search) {
        if (search.isBlank()) settingsEntries else settingsEntries.filter {
            it.title.contains(search, true) || it.subtitle.contains(search, true)
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Настройки", fontWeight = FontWeight.SemiBold) }) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text("Поиск по настройкам") }
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                item { Text("Интерфейс", Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("appearance", "catalog", "media") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Навигация", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id == "navigation" }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Чтение", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("reading", "filters") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Приватность и защита", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("privacy", "security") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Данные", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("storage", "backup") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
                item { Text("Дополнительно", Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                items(entries.filter { it.id in setOf("posting", "about") }, key = { it.id }) {
                    SettingsRow(it, onOpenCategory)
                }
            }
        }
    }
}

private fun settingsIcon(id: String): androidx.compose.ui.graphics.vector.ImageVector = with(Icons.Filled) {
    when (id) {
        "appearance" -> Palette
        "catalog" -> GridView
        "media" -> PhotoLibrary
        "navigation" -> SwapHoriz
        "reading" -> MenuBook
        "filters" -> FilterList
        "privacy" -> VisibilityOff
        "security" -> Lock
        "storage" -> Storage
        "backup" -> Backup
        "posting" -> Edit
        else -> Info
    }
}

@Composable
private fun SettingsRow(entry: SettingsEntry, onClick: (String) -> Unit) {
    ListItem(
        headlineContent = { Text(entry.title, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(entry.subtitle) },
        leadingContent = { Icon(settingsIcon(entry.id), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable { onClick(entry.id) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsCategoryScreen(
    category: String,
    onBack: () -> Unit,
    httpClient: HttpClient,
    navigationStore: AppNavigationStore,
    boardLibraryStore: BoardLibraryStore,
    threadLibraryStore: ThreadLibraryStore,
    archiveStore: OfflineArchiveStore,
    downloadManager: OfflineDownloadManager,
    onOpenThread: (String, Int, String) -> Unit,
    onOpenMediaLibrary: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val navigationState by navigationStore.state.collectAsStateWithLifecycle()
    val boardState by boardLibraryStore.state.collectAsStateWithLifecycle()
    val contentFilterStore = remember(context) { ContentFilterStore.getInstance(context) }
    val contentFilterState by contentFilterStore.state.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var showOfflineArchives by rememberSaveable(category) { mutableStateOf(false) }
    var showMediaLibrarySettings by rememberSaveable(category) { mutableStateOf(false) }
    var playbackSpeed by rememberSaveable { mutableFloatStateOf(prefs.getFloat("playbackSpeed", 1f)) }
    var readingDensity by rememberSaveable { mutableIntStateOf(prefs.getInt("readingDensity", 1).coerceIn(0, 2)) }
    var catalogColumns by rememberSaveable { mutableIntStateOf(prefs.getInt("catalogColumns", 2).coerceIn(2, 4)) }
    var speedMenu by remember { mutableStateOf(false) }
    var backupStatus by rememberSaveable(category) { mutableStateOf<String?>(null) }
    var storageConfirmation by rememberSaveable(category) { mutableStateOf<String?>(null) }
    var storageBusy by remember { mutableStateOf(false) }
    var storageStatus by rememberSaveable(category) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = BackupManager.export(context)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                        ?: throw IOException("Не удалось открыть файл для записи.")
                }
                backupStatus = "Резервная копия сохранена. Размер: " + bytes.size + " байт."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                backupStatus = error.localizedMessage ?: "Не удалось создать резервную копию."
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = readBackupFile(context, uri)
                val result = BackupManager.restore(context, bytes)
                navigationStore.reload()
                boardLibraryStore.reload()
                threadLibraryStore.reload()
                ContentFilterStore.getInstance(context).reload()
                CombinedCatalogStore.getInstance(context).reload()
                MyPostsStore.getInstance(context).reload()
                SavedCatalogSearchStore.getInstance(context).reload()
                httpClient.setSlowConnection(prefs.getBoolean("slowConnection", false))
                revision++
                backupStatus = "Восстановлено значений: " + result.restoredValues +
                    " · разделов: " + result.restoredStores.size
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                backupStatus = error.localizedMessage ?: "Не удалось восстановить резервную копию."
            }
        }
    }
    LaunchedEffect(revision) {
        playbackSpeed = prefs.getFloat("playbackSpeed", 1f)
        readingDensity = prefs.getInt("readingDensity", 1).coerceIn(0, 2)
        catalogColumns = prefs.getInt("catalogColumns", 2).coerceIn(2, 4)
    }
    BackHandler(enabled = showOfflineArchives || showMediaLibrarySettings) {
        if (showMediaLibrarySettings) showMediaLibrarySettings = false else showOfflineArchives = false
    }
    fun bool(key: String, default: Boolean) = prefs.getBoolean(key, default)
    fun setBool(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply(); revision++ }
    val entry = settingsEntries.firstOrNull { it.id == category } ?: settingsEntries.last()
    Scaffold(topBar = {
        if (!showOfflineArchives && !showMediaLibrarySettings) {
            TopAppBar(title = { Text(entry.title) }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
            })
        }
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            when (category) {
                "catalog" -> {
                    PreferenceToggle("Режим сетки по умолчанию", bool("catalogGrid", false), { setBool("catalogGrid", it) })
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Колонок в сетке: " + catalogColumns, Modifier.weight(1f))
                        IconButton(onClick = {
                            catalogColumns = (catalogColumns - 1).coerceAtLeast(2)
                            prefs.edit().putInt("catalogColumns", catalogColumns).apply()
                        }, enabled = catalogColumns > 2) { Text("−") }
                        IconButton(onClick = {
                            catalogColumns = (catalogColumns + 1).coerceAtMost(4)
                            prefs.edit().putInt("catalogColumns", catalogColumns).apply()
                        }, enabled = catalogColumns < 4) { Text("+") }
                    }
                    PreferenceInfo("Режим сетки и число колонок применяются к каталогу тредов. Переключить список и сетку также можно прямо в каталоге.")
                }
                "media" -> {
                    if (showMediaLibrarySettings) {
                        MediaLibrarySettingsContent(onBack = { showMediaLibrarySettings = false })
                    } else {
                        PreferenceToggle("Раскрывать картинки в тредах", bool("expandThreads", false), { setBool("expandThreads", it) })
                        PreferenceToggle("Раскрывать картинки в ветках ответов", bool("expandPosts", false), { setBool("expandPosts", it) })
                        PreferenceToggle("Раскрывать картинки в галерее", bool("expandGallery", false), { setBool("expandGallery", it) })
                        PreferenceToggle("Показывать расширение файла", bool("showMediaExt", false), { setBool("showMediaExt", it) })
                        PreferenceToggle("Показывать размер файла", bool("showMediaSize", false), { setBool("showMediaSize", it) })
                        PreferenceToggle("Играть mp4 прямо в ленте", bool("videoInline", false), { setBool("videoInline", it) })
                        PreferenceToggle("Запускать видео без звука", bool("muteVideosByDefault", false), { setBool("muteVideosByDefault", it) })
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Скорость видео по умолчанию", Modifier.weight(1f))
                            Box {
                                TextButton(onClick = { speedMenu = true }) { Text(playbackSpeed.toString() + "×") }
                                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                                        DropdownMenuItem(text = { Text(speed.toString() + "×") }, onClick = {
                                            playbackSpeed = speed
                                            prefs.edit().putFloat("playbackSpeed", speed).apply()
                                            speedMenu = false
                                        })
                                    }
                                }
                            }
                        }
                        PreferenceToggle("Режим только текста (без медиа)", bool("disableMedia", false), { setBool("disableMedia", it) })
                        Button(onClick = { showMediaLibrarySettings = true }, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("Настройки медиатеки")
                        }
                        PreferenceInfo("Параметры выше относятся к медиа в тредах и галерее. Настройки открытия, разделов, сортировки и карточек находятся отдельно в настройках медиатеки.")
                    }
                }
                "reading" -> {
                    Text("Плотность постов", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Компактно", 1 to "Обычно", 2 to "Свободно").forEach { (value, title) ->
                            FilterChip(selected = readingDensity == value, onClick = {
                                readingDensity = value
                                prefs.edit().putInt("readingDensity", value).apply()
                                revision++
                            }, label = { Text(title) })
                        }
                    }
                    PreferenceToggle("Автообновление каталога (раз в 30 секунд)", bool("autoRefreshCatalog", false), { setBool("autoRefreshCatalog", it) })
                    PreferenceToggle("Автообновление постов (раз в 30 секунд)", bool("autoRefresh", true), { setBool("autoRefresh", it) })
                    PreferenceToggle("Скрывать верхнюю панель при прокрутке", bool("hideTopBar", true), { setBool("hideTopBar", it) })
                    PreferenceToggle("Скрывать медиа при чтении", bool("readingHideMedia", false), { setBool("readingHideMedia", it) })
                    PreferenceInfo("Скрытие медиа убирает вложения из ленты, но оставляет доступ к галерее. Автообновление приостанавливается в режиме медленного соединения.")
                }
                "navigation" -> NavigationSettingsContent(navigationStore, boardLibraryStore, prefs)
                "filters" -> {
                    PreferenceToggle("Скрывать доски 18+", boardState.hideNsfw, boardLibraryStore::setHideNsfw)
                    ContentFilterSettingsContent(boardLibraryStore)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Text("Управление состоянием тредов", Modifier.padding(start = 16.dp, top = 8.dp),
                        style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = { contentFilterStore.clearCollapsedThreads() },
                        enabled = contentFilterState.collapsedThreads.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Развернуть свёрнутые треды (${contentFilterState.collapsedThreads.size})")
                    }
                    TextButton(
                        onClick = { contentFilterStore.clearHiddenThreads() },
                        enabled = contentFilterState.hiddenThreads.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Вернуть скрытые треды (${contentFilterState.hiddenThreads.size})")
                    }
                    PreferenceInfo("Эти действия снимают только локальные отметки скрытия и сворачивания. Сами треды, закладки и скачанные архивы не удаляются.")
                }
                "privacy" -> {
                    PreferenceToggle("Медленное соединение", bool("slowConnection", false), {
                        setBool("slowConnection", it)
                        httpClient.setSlowConnection(it)
                    })
                    PreferenceToggle("Отключить историю", !navigationState.historyEnabled, { disabled ->
                        navigationStore.setHistoryEnabled(!disabled)
                        if (disabled) threadLibraryStore.clearHistory()
                    })
                    PreferenceToggle("Режим паранойи", bool("paranoia", false), { setBool("paranoia", it) })
                    PreferenceToggle("Отключить анимации", bool("disableAnimations", false), { setBool("disableAnimations", it) })
                    PreferenceInfo("Медленное соединение отключает автообновление и увеличивает сетевые таймауты. Режим паранойи не записывает новые отметки прочтения и позиции прокрутки, не использует временные сетевые кэши и очищает их вместе с журналом событий. Закладки, история, архивы и сохранённые медиа остаются. Отключение анимаций действует на переходы и анимированные элементы интерфейса. При отключении истории вкладка скрывается и накопленная история очищается.")
                }
                "appearance" -> AppearanceSettingsContent()
                "security" -> {
                    PreferenceToggle("Блокировать приложение (биометрия или код устройства)", bool("appLock", false), { enabled ->
                        if (!enabled || app.chan24.android.data.appLockAvailable(context)) setBool("appLock", enabled)
                        else android.widget.Toast.makeText(context, "На устройстве не настроена биометрия или блокировка экрана", android.widget.Toast.LENGTH_LONG).show()
                    })
                    PreferenceToggle("Скрывать содержимое в списке приложений", bool("privacyBlur", true), { setBool("privacyBlur", it) })
                    PreferenceToggle("Защищать экран от скриншотов и записи", bool("hideOnCapture", false), { setBool("hideOnCapture", it) })
                    PreferenceInfo("Блокировка запрашивает биометрию или код устройства при каждом возвращении в приложение. На Android 13 и новее скрытие снимка в списке приложений не блокирует обычные скриншоты. Защита от захвата использует FLAG_SECURE и блокирует скриншоты и запись экрана. На Android 12 и старше для скрытия снимка в списке приложений также требуется FLAG_SECURE.")
                }
                "storage" -> {
                    if (showOfflineArchives) {
                        OfflineArchiveManagementScreen(archiveStore, downloadManager,
                            onBack = { showOfflineArchives = false }, onOpenThread = onOpenThread)
                    } else {
                        val archives by archiveStore.entries.collectAsStateWithLifecycle()
                        val jobs by downloadManager.jobs.collectAsStateWithLifecycle()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Хранилище", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Офлайн-треды: " + archives.size + " · активные и прерванные загрузки: " + jobs.size)
                            Button(onClick = { showOfflineArchives = true }, modifier = Modifier.fillMaxWidth()) { Text("Управление скачанными тредами") }
                            OutlinedButton(onClick = onOpenMediaLibrary, modifier = Modifier.fillMaxWidth()) { Text("Открыть медиатеку") }
                            OutlinedButton(
                                onClick = { storageConfirmation = "downloads" },
                                enabled = !storageBusy && (archives.isNotEmpty() || jobs.isNotEmpty()),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (storageBusy) "Удаляю скачанные треды…" else "Удалить все скачанные треды") }
                            OutlinedButton(
                                onClick = { storageConfirmation = "readMarks" },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Сбросить отметки прочтения") }
                            storageStatus?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            PreferenceInfo("Удаление офлайн-тредов и вложений не затрагивает закладки. Сброс отметок удаляет прогресс прочтения и сохранённые позиции прокрутки.")
                        }
                    }
                }
                "backup" -> {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Резервная копия 24chan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Экспортируются настройки, избранное, история, прогресс чтения, фильтры, собственные посты и сохранённые поиски.")
                        Button(
                            onClick = { exportBackupLauncher.launch("24chan-backup-${System.currentTimeMillis()}.json") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Создать резервную копию") }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/json", "application/octet-stream")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Восстановить из файла") }
                        PreferenceInfo("Файл версии 1 ограничен 10 МБ. Пароли, cookies, сессии, черновики, локальные файлы медиатеки и офлайн-архивы не экспортируются. Восстановление объединяет сохранённые данные с текущими.")
                        backupStatus?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                "posting" -> PostingSettingsContent()
                else -> AboutContent()
            }
        }
    }
    storageConfirmation?.let { action ->
        AlertDialog(
            onDismissRequest = { if (!storageBusy) storageConfirmation = null },
            title = { Text(if (action == "downloads") "Удалить все скачанные треды?" else "Сбросить отметки прочтения?") },
            text = { Text(if (action == "downloads")
                "Будут удалены офлайн-копии тредов и их локальные вложения. Закладки останутся."
                else "Будут сброшены отметки прочтения и сохранённые позиции прокрутки для всех тредов.") },
            confirmButton = {
                TextButton(enabled = !storageBusy, onClick = {
                    if (action == "downloads") {
                        scope.launch {
                            storageBusy = true
                            runCatching { downloadManager.clearAll() }
                                .onSuccess { storageStatus = "Все скачанные треды и загрузки удалены. Закладки сохранены." }
                                .onFailure { storageStatus = it.localizedMessage ?: "Не удалось удалить скачанные треды." }
                            storageBusy = false
                            storageConfirmation = null
                        }
                    } else {
                        threadLibraryStore.clearReadProgress()
                        storageStatus = "Отметки прочтения и позиции прокрутки сброшены."
                        storageConfirmation = null
                    }
                }) { Text("Подтвердить") }
            },
            dismissButton = {
                TextButton(enabled = !storageBusy, onClick = { storageConfirmation = null }) { Text("Отмена") }
            }
        )
    }
    @Suppress("UNUSED_EXPRESSION") revision
}


private suspend fun readBackupFile(context: android.content.Context, uri: android.net.Uri): ByteArray =
    withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Не удалось открыть файл резервной копии.")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                if (total > BackupCodec.MAX_BYTES) throw IOException("Файл резервной копии превышает 10 МБ.")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }

@Composable
private fun NavigationSettingsContent(
    store: AppNavigationStore,
    boardLibraryStore: BoardLibraryStore,
    prefs: android.content.SharedPreferences
) {
    val state by store.state.collectAsStateWithLifecycle()
    val boardState by boardLibraryStore.state.collectAsStateWithLifecycle()
    var sectionRevision by remember { mutableIntStateOf(0) }
    val showBookmarks = remember(sectionRevision) { prefs.getBoolean("threadsShowBookmarks", true) }
    val showDownloaded = remember(sectionRevision) { prefs.getBoolean("threadsShowDownloaded", true) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "threadsShowBookmarks" || key == "threadsShowDownloaded" ||
                key == "historyShowHistory" || key == "historyShowMyPosts" || key == "historyShowReplies") {
                sectionRevision++
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(Modifier.fillMaxWidth()) {
        Text("Раздел «Доски»", Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        PreferenceToggle("Недавние доски", boardState.showRecent, boardLibraryStore::setShowRecent)
        PreferenceToggle("Закреплённые доски", boardState.showPinned, boardLibraryStore::setShowPinned)
        PreferenceToggle("Избранные доски", !boardState.hideFavorites, { boardLibraryStore.setHideFavorites(!it) })
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Text("Разделы «Избранное»", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        PreferenceToggle("Доски", boardState.showFavoritesBoards, { boardLibraryStore.setFavoriteSectionVisible("boards", it) },
            enabled = !boardState.showFavoritesBoards || boardState.showFavoritesCatalog || boardState.showFavoriteGroups)
        PreferenceToggle("Каталог тредов", boardState.showFavoritesCatalog, { boardLibraryStore.setFavoriteSectionVisible("catalog", it) },
            enabled = boardState.showFavoritesCatalog || boardState.showFavoritesBoards || boardState.showFavoriteGroups)
        PreferenceToggle("Группы досок", boardState.showFavoriteGroups, { boardLibraryStore.setFavoriteSectionVisible("groups", it) },
            enabled = boardState.showFavoriteGroups || boardState.showFavoritesBoards || boardState.showFavoritesCatalog)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Text("Разделы «Треды»", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        PreferenceToggle("Закладки", showBookmarks, { enabled ->
            prefs.edit().putBoolean("threadsShowBookmarks", enabled).apply()
            sectionRevision++
        }, enabled = !showBookmarks || showDownloaded)
        PreferenceToggle("Скачанные треды", showDownloaded, { enabled ->
            prefs.edit().putBoolean("threadsShowDownloaded", enabled).apply()
            sectionRevision++
        }, enabled = !showDownloaded || showBookmarks)
        PreferenceInfo("Вкладка «Треды» должна содержать хотя бы один внутренний раздел. Если оставить только один, переключатель разделов автоматически скроется.")
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Text("Разделы «История»", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        val showHistory = remember(sectionRevision) { prefs.getBoolean("historyShowHistory", true) }
        val showMyPosts = remember(sectionRevision) { prefs.getBoolean("historyShowMyPosts", true) }
        val showReplies = remember(sectionRevision) { prefs.getBoolean("historyShowReplies", true) }
        PreferenceToggle("История просмотров", showHistory, { enabled ->
            prefs.edit().putBoolean("historyShowHistory", enabled).apply()
            sectionRevision++
        }, enabled = !showHistory || showMyPosts || showReplies)
        PreferenceToggle("Мои посты", showMyPosts, { enabled ->
            prefs.edit().putBoolean("historyShowMyPosts", enabled).apply()
            sectionRevision++
        }, enabled = !showMyPosts || showHistory || showReplies)
        PreferenceToggle("Ответы", showReplies, { enabled ->
            prefs.edit().putBoolean("historyShowReplies", enabled).apply()
            sectionRevision++
        }, enabled = !showReplies || showHistory || showMyPosts)
        PreferenceInfo("Во вкладке «История» должен оставаться хотя бы один внутренний раздел. Отключение истории просмотров в настройках приватности отдельно управляет сбором просмотренных тредов.")
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))

        PreferenceToggle("Автоматически скрывать нижнюю панель в открытом треде",
            state.autoHideBottomBar, store::setAutoHideBottomBar)
        PreferenceToggle("Повторное нажатие вкладки возвращает к началу",
            state.reselectTabReturnsToRoot, store::setReselectTabReturnsToRoot)
        Text("Вкладки", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        state.order.forEachIndexed { index, tab ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tab.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (tab != AppTab.SETTINGS) {
                    Switch(checked = tab !in state.hiddenTabs, onCheckedChange = { store.setTabVisible(tab, it) })
                } else {
                    Text("Всегда", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { store.moveTab(tab, -1) }, enabled = index > 0) { Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp, contentDescription = "Выше") }
                IconButton(onClick = { store.moveTab(tab, 1) }, enabled = index < state.order.lastIndex) { Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = "Ниже") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        PreferenceInfo("Настройки сохраняются на устройстве. Вкладка «Настройки» всегда остаётся доступной; раздел «История» скрывается при отключении истории.")
    }
}

@Composable
private fun PreferenceToggle(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    ListItem(headlineContent = { Text(title) }, trailingContent = {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    })
}

@Composable
private fun PreferenceInfo(message: String) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PostingSettingsContent() {
    val context = LocalContext.current
    val api = remember { PostingApi(context) }
    val prefs = remember { context.getSharedPreferences("app-settings", android.content.Context.MODE_PRIVATE) }
    val draftPrefs = remember { context.getSharedPreferences("posting-drafts", android.content.Context.MODE_PRIVATE) }
    val composeDraftStore = remember { ComposeDraftStore.getInstance(context) }
    val composeDraftRevision by composeDraftStore.revision.collectAsStateWithLifecycle()
    val fourChanDraftPrefs = remember { context.getSharedPreferences("fourchan-drafts", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var postName by rememberSaveable { mutableStateOf(prefs.getString("postName", "") ?: "") }
    var fourChanName by rememberSaveable { mutableStateOf(prefs.getString("fourChanPostName", "") ?: "") }
    var stripMetadata by rememberSaveable { mutableStateOf(prefs.getBoolean("stripMetadata", true)) }
    var passcode by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf("Статус сессии не проверен.") }
    var fourChanStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var draftRevision by remember { mutableIntStateOf(0) }
    var twoChanDraftCount by remember { mutableIntStateOf(0) }
    var twoChanDraftBytes by remember { mutableStateOf(0L) }
    var pendingAction by remember { mutableStateOf<String?>(null) }

    DisposableEffect(draftPrefs, fourChanDraftPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            draftRevision++
        }
        draftPrefs.registerOnSharedPreferenceChangeListener(listener)
        fourChanDraftPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            draftPrefs.unregisterOnSharedPreferenceChangeListener(listener)
            fourChanDraftPrefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    LaunchedEffect(composeDraftRevision) {
        twoChanDraftCount = composeDraftStore.count()
        twoChanDraftBytes = composeDraftStore.totalAttachmentBytes()
    }
    val fourChanDraftCount = remember(draftRevision) {
        fourChanDraftPrefs.all.keys.count { it.startsWith("draft:") }
    }
    val fourChanBoardNameCount = remember(draftRevision, prefs.all) {
        prefs.all.keys.count { it.startsWith("fourChanBoardName:") }
    }

    LaunchedEffect(Unit) {
        val origins = listOf("https://boards.4chan.org", "https://sys.4chan.org", "https://4chan.org",
            "https://boards.4channel.org", "https://sys.4channel.org", "https://4channel.org")
        val found = origins.any { !CookieManager.getInstance().getCookie(it).isNullOrBlank() }
        fourChanStatus = if (found) {
            "Локальные cookies 4chan сохранены. Это не подтверждает активность 4chan Pass."
        } else {
            "Локальные cookies 4chan не найдены."
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("2ch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = postName,
            onValueChange = { postName = it; prefs.edit().putString("postName", it).apply() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Имя по умолчанию") },
            singleLine = true
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Удалять EXIF и геотеги из картинок", Modifier.weight(1f))
            Switch(
                checked = stripMetadata,
                onCheckedChange = {
                    stripMetadata = it
                    prefs.edit().putBoolean("stripMetadata", it).apply()
                }
            )
        }
        Text(
            "С пасскодом CAPTCHA не требуется. Сам пасскод не сохраняется: приложение хранит только серверную cookie-сессию.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = passcode,
            onValueChange = { passcode = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Пасскод 2ch") },
            singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
            )
        )
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    status = try {
                        api.passLogin(passcode)
                        passcode = ""
                        "Пасскод принят сервером. Сессия создана."
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        e.localizedMessage ?: "Не удалось войти."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && passcode.isNotBlank()
        ) { Text(if (busy) "Вхожу…" else "Войти по пасскоду") }
        OutlinedButton(
            onClick = {
                scope.launch {
                    busy = true
                    status = try {
                        if (api.passSessionActive()) {
                            "Сервер подтвердил активную сессию без CAPTCHA."
                        } else {
                            "Сессия не действует; потребуется CAPTCHA или повторный вход."
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        e.localizedMessage ?: "Не удалось проверить сессию."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy
        ) { Text("Проверить сессию") }
        TextButton(
            onClick = { api.logout(); status = "Локальная сессия 2ch очищена." },
            enabled = !busy
        ) { Text("Выйти из пасскода") }
        Text(
            "Черновики: " + twoChanDraftCount + " / 50 · " +
                String.format(java.util.Locale.US, "%.1f МБ", twoChanDraftBytes / (1024.0 * 1024.0)),
            style = MaterialTheme.typography.bodySmall
        )
        TextButton(
            onClick = { pendingAction = "clearTwoChanDrafts" },
            enabled = twoChanDraftCount > 0
        ) { Text("Удалить все черновики Двача") }
        Text(
            "Черновики 2ch хранятся отдельно от настроек. Режим паранойи отключает автосохранение. Незавершённая отправка сохраняет защитную отметку, чтобы не допустить случайного дубля.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        HorizontalDivider()
        Text("4chan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = fourChanName,
            onValueChange = {
                fourChanName = it
                prefs.edit().putString("fourChanPostName", it).apply()
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Имя по умолчанию для 4chan") },
            singleLine = true
        )
        Text(
            "Имя, введённое на конкретной доске, запоминается отдельно от общего значения по умолчанию. Форма, CAPTCHA и вложения работают через официальный сайт внутри приложения; cookies сохраняются между открытиями.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text("Черновики 4chan: $fourChanDraftCount", style = MaterialTheme.typography.bodySmall)
        Text("Запомненные имена досок: $fourChanBoardNameCount", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(
            onClick = { pendingAction = "clearFourChanSession" },
            enabled = !busy
        ) { Text("Очистить сессию 4chan") }
        OutlinedButton(
            onClick = {
                val hosts = listOf(
                    "https://boards.4chan.org", "https://sys.4chan.org", "https://4chan.org",
                    "https://boards.4channel.org", "https://sys.4channel.org", "https://4channel.org"
                )
                val cookieManager = CookieManager.getInstance()
                val found = hosts.any { !cookieManager.getCookie(it).isNullOrBlank() }
                fourChanStatus = when {
                    found -> "Локальные cookies 4chan сохранены. Это не подтверждает активность 4chan Pass."
                    else -> "Локальные cookies 4chan не найдены."
                }
            },
            enabled = !busy
        ) { Text("Проверить состояние сессии") }
        OutlinedButton(
            onClick = { pendingAction = "clearFourChanDrafts" },
            enabled = fourChanDraftCount > 0
        ) { Text("Удалить черновики 4chan") }
        OutlinedButton(
            onClick = { pendingAction = "clearFourChanBoardNames" },
            enabled = fourChanBoardNameCount > 0
        ) { Text("Сбросить имена для досок") }
        fourChanStatus?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "Для нового треда 4chan требует изображение. Сайт может потребовать ожидание после CAPTCHA. Статус показывает наличие локальных cookies, а не подтверждает активность 4chan Pass. Режим паранойи отключает сохранение черновиков.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }

    val action = pendingAction
    if (action != null) {
        val title = when (action) {
            "clearTwoChanDrafts" -> "Удалить черновики Двача?"
            "clearFourChanDrafts" -> "Удалить черновики 4chan?"
            "clearFourChanBoardNames" -> "Сбросить имена досок?"
            else -> "Очистить сессию 4chan?"
        }
        val message = when (action) {
            "clearTwoChanDrafts" -> "Будут удалены только черновики 2ch. Черновики 4chan, список своих постов, избранное и история не затрагиваются."
            "clearFourChanDrafts" -> "Будут удалены только текстовые черновики 4chan. Cookies, защитные отметки незавершённых отправок, черновики 2ch и имена досок останутся."
            "clearFourChanBoardNames" -> "Будут сброшены только имена, запомненные отдельно для досок 4chan. Общее имя по умолчанию останется прежним."
            else -> "Будут удалены cookies и локальные данные доменов 4chan.org и 4channel.org. Данные 2ch и другие настройки не затрагиваются."
        }
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    when (action) {
                        "clearTwoChanDrafts" -> {
                            scope.launch {
                                runCatching {
                                    composeDraftStore.clearAll()
                                    draftPrefs.edit().also { edit ->
                                        draftPrefs.all.keys.filter { it.startsWith("draft:") }.forEach { key -> edit.remove(key) }
                                    }.apply()
                                }.onSuccess {
                                    twoChanDraftCount = 0
                                    twoChanDraftBytes = 0L
                                    status = "Черновики 2ch и их вложения удалены. Защитные отметки отправки сохранены."
                                }.onFailure {
                                    status = it.localizedMessage ?: "Не удалось удалить черновики."
                                }
                            }
                        }
                        "clearFourChanDrafts" -> {
                            fourChanDraftPrefs.edit().also { edit ->
                                fourChanDraftPrefs.all.keys.filter { it.startsWith("draft:") }.forEach { key -> edit.remove(key) }
                            }.apply()
                            fourChanStatus = "Черновики 4chan удалены. Защитные отметки отправки и сессия не затронуты."
                        }
                        "clearFourChanBoardNames" -> {
                            prefs.edit().also { edit ->
                                prefs.all.keys.filter { it.startsWith("fourChanBoardName:") }.forEach { key -> edit.remove(key) }
                            }.apply()
                            fourChanStatus = "Имена для досок 4chan сброшены. Общее имя по умолчанию не изменено."
                        }
                        else -> {
                            clearFourChanWebsiteData()
                            fourChanStatus = "Локальные cookies и данные сайта 4chan очищены."
                        }
                    }
                    pendingAction = null
                    draftRevision++
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Отмена") } }
        )
    }
}

private fun clearFourChanWebsiteData() {
    val manager = CookieManager.getInstance()
    val origins = listOf(
        "https://boards.4chan.org", "https://sys.4chan.org", "https://4chan.org",
        "https://boards.4channel.org", "https://sys.4channel.org", "https://4channel.org"
    )
    val cookieNames = origins.flatMap { origin ->
        manager.getCookie(origin).orEmpty().split(";").mapNotNull { pair ->
            pair.trim().substringBefore("=").takeIf { it.isNotBlank() }
        }
    }.toSet()
    val domains = listOf(".4chan.org", ".4channel.org")
    for (origin in origins) {
        for (name in cookieNames) {
            manager.setCookie(origin, "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure")
            for (domain in domains) {
                manager.setCookie(origin, "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=$domain; Secure")
            }
        }
        WebStorage.getInstance().deleteOrigin(origin)
    }
    manager.flush()
}
