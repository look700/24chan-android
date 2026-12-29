package app.chan24.android.presentation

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

@Composable
internal fun PostingSettingsContent() {
    val context = LocalContext.current
    val api = remember { PostingApi(context) }
    val prefs = remember { SecurePrefs.open(context, "app-settings") }
    val draftPrefs = remember { SecurePrefs.open(context, "posting-drafts") }
    val composeDraftStore = remember { ComposeDraftStore.getInstance(context) }
    val composeDraftRevision by composeDraftStore.revision.collectAsStateWithLifecycle()
    val fourChanDraftPrefs = remember { SecurePrefs.open(context, "fourchan-drafts") }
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

internal fun clearFourChanWebsiteData() {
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
