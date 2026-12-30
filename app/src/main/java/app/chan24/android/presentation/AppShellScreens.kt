package app.chan24.android.presentation

import app.chan24.android.data.BookmarkNotifier
import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import app.chan24.android.data.ThreadCollectionsStore
import app.chan24.android.data.ComposeDraftStore
import app.chan24.android.data.HttpClient
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import android.webkit.CookieManager
import android.webkit.WebStorage
import app.chan24.android.domain.AppTab

internal data class SettingsEntry(val id: String, val title: String, val subtitle: String, val icon: String)

internal val settingsEntries = listOf(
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
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val settingsListState = rememberLazyListState()
    val entries = remember(search) {
        if (search.isBlank()) settingsEntries else settingsEntries.filter {
            it.title.contains(search, true) || it.subtitle.contains(search, true)
        }
    }
    val groups = remember(entries) {
        listOf(
            "Интерфейс" to setOf("appearance", "catalog", "media"),
            "Навигация" to setOf("navigation"),
            "Чтение" to setOf("reading", "filters"),
            "Приватность и защита" to setOf("privacy", "security"),
            "Данные" to setOf("storage", "backup"),
            "Дополнительно" to setOf("posting", "about")
        ).mapNotNull { (title, ids) ->
            title to entries.filter { it.id in ids }
        }.filter { it.second.isNotEmpty() }
    }
    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            title = { Text("Настройки", fontWeight = FontWeight.SemiBold) },
            actions = {
                IconButton(onClick = {
                    searchExpanded = !searchExpanded
                    if (!searchExpanded) search = ""
                }) {
                    Icon(
                        if (searchExpanded) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (searchExpanded) "Закрыть поиск" else "Поиск по настройкам"
                    )
                }
            }
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (searchExpanded) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(52.dp),
                    singleLine = true,
                    placeholder = { Text("Поиск по настройкам") },
                    trailingIcon = {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Очистить поиск")
                        }
                    }
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = settingsListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(groups, key = { it.first }) { (title, groupEntries) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            title,
                            Modifier.padding(start = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column {
                                groupEntries.forEachIndexed { index, entry ->
                                    if (index > 0) HorizontalDivider(
                                        Modifier.padding(start = 54.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    )
                                    SettingsRow(entry, onOpenCategory)
                                }
                            }
                        }
                    }
                }
                if (groups.isEmpty()) {
                    item {
                        Text(
                            "Ничего не найдено",
                            Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            FastScrollArrows(settingsListState)
            }
        }
    }
}

internal fun settingsIcon(id: String): androidx.compose.ui.graphics.vector.ImageVector = with(Icons.Filled) {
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
internal fun SettingsRow(entry: SettingsEntry, onClick: (String) -> Unit) {
    ListItem(
        headlineContent = { Text(entry.title, fontWeight = FontWeight.Medium) },
        leadingContent = { Icon(settingsIcon(entry.id), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.fillMaxWidth().clickable { onClick(entry.id) }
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
    val settingsListState = rememberLazyListState()
    val context = LocalContext.current
    val prefs = remember { SecurePrefs.open(context, "app-settings") }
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
                ThreadCollectionsStore.getInstance(context).reload()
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
            CenterAlignedTopAppBar(
                title = { Text(entry.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    }) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).then(
                if (category == "storage" || category == "appearance") Modifier else Modifier.verticalScroll(rememberScrollState())
            )
        ) {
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
                                ModernDropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                                        ModernDropdownMenuItem(text = { Text(speed.toString() + "×") }, onClick = {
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
                        StorageManagementScreen(
                            threadLibraryStore = threadLibraryStore,
                            archiveStore = archiveStore,
                            downloadManager = downloadManager,
                            onOpenArchives = { showOfflineArchives = true },
                            onOpenMediaLibrary = onOpenMediaLibrary
                        )
                    }
                }
                "backup" -> {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Резервная копия 24chan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Экспортируются настройки, избранное, история, прогресс чтения, фильтры, подборки тредов, собственные посты и сохранённые поиски.")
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
internal fun NavigationSettingsContent(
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
        Text("Уведомления", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        val notifyContext = LocalContext.current
        val notifyPrefs = remember { SecurePrefs.open(notifyContext, "app-settings") }
        var notifyEnabled by remember { mutableStateOf(notifyPrefs.getBoolean(BookmarkNotifier.KEY_ENABLED, false)) }
        val notifyParanoia = notifyPrefs.getBoolean("paranoia", false)
        fun applyNotify(enabled: Boolean) {
            notifyEnabled = enabled
            notifyPrefs.edit().putBoolean(BookmarkNotifier.KEY_ENABLED, enabled).apply()
            BookmarkNotifier.sync(notifyContext)
        }
        val notifyPermission = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted -> applyNotify(granted) }
        PreferenceToggle("Новые посты в закладках", notifyEnabled && !notifyParanoia, { wanted ->
            if (wanted && BookmarkNotifier.needsPermissionRequest(notifyContext)) {
                notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else applyNotify(wanted)
        }, enabled = !notifyParanoia)
        PreferenceInfo(
            if (notifyParanoia) "В режиме паранойи уведомления отключены."
            else "Раз в ~30 минут приложение проверяет закладки в фоне и сообщает о новых постах. Выключено по умолчанию. Текст уведомления скрыт на заблокированном экране."
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Text("Android", Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        var hapticEnabled by remember { mutableStateOf(notifyPrefs.getBoolean(Haptics.KEY, true)) }
        PreferenceToggle("Тактильный отклик", hapticEnabled, { enabled ->
            hapticEnabled = enabled
            notifyPrefs.edit().putBoolean(Haptics.KEY, enabled).apply()
        })
        PreferenceInfo("Лёгкая вибрация при закладках, обновлении и отправке поста. Работает только если вибрация включена в системе.")
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable {
                        runCatching {
                            notifyContext.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                    android.net.Uri.parse("package:" + notifyContext.packageName)
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Открывать ссылки 2ch и 4chan в приложении", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = null)
            }
            PreferenceInfo("Откроются системные настройки: включите «Открывать поддерживаемые ссылки» и отметьте нужные адреса.")
        }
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
internal fun PreferenceToggle(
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
internal fun PreferenceInfo(message: String) {
    Text(
        message,
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
