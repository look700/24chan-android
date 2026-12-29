package app.chan24.android.presentation

import androidx.compose.foundation.horizontalScroll
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Close
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chan24.android.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.UUID
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun PostingComposeDialog(
    boardId: String,
    threadNumber: Int,
    initialText: String = "",
    onDismiss: () -> Unit,
    onPosted: (Int) -> Unit
) {
    if (boardId.startsWith("4:")) {
        FourChanPostingDialog(boardId.removePrefix("4:"), threadNumber, initialText, onDismiss, onPosted)
    } else {
        TwoChanPostingDialog(boardId, threadNumber, initialText, onDismiss, onPosted)
    }
}

@Composable
private fun TwoChanPostingDialog(
    board: String, thread: Int, initialText: String, onDismiss: () -> Unit, onPosted: (Int) -> Unit
) {
    val context = LocalContext.current
    val api = remember { PostingApi(context) }
    val prefs = remember { app.chan24.android.data.SecurePrefs.open(context, "posting-drafts") }
    val appPrefs = remember { app.chan24.android.data.SecurePrefs.open(context, "app-settings") }
    val paranoia = remember { appPrefs.getBoolean("paranoia", false) }
    val draftStore = remember { ComposeDraftStore.getInstance(context) }
    val key = "draft:"+board+":"+thread
    val reviewKey = "uncertain:"+board+":"+thread
    var name by rememberSaveable { mutableStateOf(app.chan24.android.data.SecurePrefs.open(context, "app-settings").getString("postName","") ?: "") }
        var subject by rememberSaveable { mutableStateOf("") }
    var comment by rememberSaveable { mutableStateOf(initialText) }
    var commentSelection by remember { mutableStateOf(androidx.compose.ui.text.TextRange(initialText.length)) }
    fun wrapSelection(open: String, close: String) {
        val start = minOf(commentSelection.start, commentSelection.end).coerceIn(0, comment.length)
        val end = maxOf(commentSelection.start, commentSelection.end).coerceIn(0, comment.length)
        comment = comment.substring(0, start) + open + comment.substring(start, end) + close + comment.substring(end)
        commentSelection = if (start == end) androidx.compose.ui.text.TextRange(start + open.length)
        else androidx.compose.ui.text.TextRange(start + open.length, end + open.length)
    }
    fun quoteLines() {
        val start = minOf(commentSelection.start, commentSelection.end).coerceIn(0, comment.length)
        val end = maxOf(commentSelection.start, commentSelection.end).coerceIn(0, comment.length)
        val lineStart = comment.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (start == 0 || it < 0) 0 else it + 1 }
        val block = comment.substring(lineStart, end)
        val quoted = block.split('\n').joinToString("\n") { if (it.startsWith(">")) it else ">$it" }
        comment = comment.substring(0, lineStart) + quoted + comment.substring(end)
        commentSelection = androidx.compose.ui.text.TextRange(lineStart + quoted.length)
    }
    var sage by rememberSaveable { mutableStateOf(false) }
    var opMark by rememberSaveable { mutableStateOf(false) }
    var files by remember { mutableStateOf(emptyList<PostingAttachment>()) }
    var activeDraftId by rememberSaveable(board, thread) { mutableStateOf<String?>(null) }
    var activeDraftTitle by rememberSaveable(board, thread) { mutableStateOf("Черновик") }
    var draftRecords by remember { mutableStateOf<List<ComposeSavedDraft>>(emptyList()) }
    var draftReady by remember { mutableStateOf(false) }
    var showDraftLibrary by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ComposeSavedDraft?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<PostingCaptchaStart?>(null) }
    var captchaStep by remember { mutableStateOf<PostingCaptchaStep?>(null) }
    var captchaVisible by remember { mutableStateOf(false) }
    var challenge by remember { mutableStateOf<PostingChallenge?>(null) }
    var busy by remember { mutableStateOf(false) }
    var emojiBase by remember { mutableStateOf(0) }
    var clicks by remember { mutableStateOf(0) }
    var cooldown by remember { mutableStateOf(0) }
    var canRetry by remember { mutableStateOf(false) }
    var acceptedNotice by remember { mutableStateOf(false) }
    LaunchedEffect(cooldown > 0) {
        while (cooldown > 0) { kotlinx.coroutines.delay(1000); cooldown -= 1 }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var uncertain by remember { mutableStateOf(prefs.getBoolean(reviewKey,false)) }
    var posted by remember { mutableIntStateOf(0) }
    val scope= rememberCoroutineScope()

    val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val added=mutableListOf<PostingAttachment>()
            for(uri in uris) {
                if(files.size+added.size>=4) break
                runCatching {
                    val mime=context.contentResolver.getType(uri) ?: "application/octet-stream"
                    val allowed=setOf("image/jpeg","image/png","image/gif","image/webp","video/mp4","video/webm","video/x-matroska","video/quicktime","audio/ogg","audio/mpeg","audio/mp4","audio/wav")
                    require(mime in allowed) { "Формат файла не поддерживается: "+mime }
                    val remainingBytes = 40L * 1024 * 1024 - files.sumOf { it.bytes.size.toLong() } - added.sumOf { it.bytes.size.toLong() }
                    require(remainingBytes > 0) { "Общий размер вложений не должен превышать 40 МБ." }
                    val rawBytes=context.contentResolver.openInputStream(uri)?.use { input ->
                        val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192); var total=0L
                        while(true) { val n=input.read(buffer); if(n<0) break; total+=n; require(total<=remainingBytes) { "Общий размер вложений не должен превышать 40 МБ." }; out.write(buffer,0,n) }
                        out.toByteArray()
                    } ?: error("Не удалось прочитать файл.")
                    val strip = app.chan24.android.data.SecurePrefs.open(context, "app-settings").getBoolean("stripMetadata",true)
                    val bytes = if(strip && (mime=="image/jpeg" || mime=="image/png")) stripPostingImageMetadata(rawBytes,mime) else rawBytes
                    require(bytes.isNotEmpty())
                    val ext=when(mime) {
                        "image/jpeg"->"jpg"; "image/png"->"png"; "image/gif"->"gif"; "image/webp"->"webp"
                        "video/mp4"->"mp4"; "video/webm"->"webm"; "video/x-matroska"->"mkv"; "video/quicktime"->"mov"
                        "audio/ogg"->"ogg"; "audio/mpeg"->"mp3"; "audio/mp4"->"m4a"; "audio/wav"->"wav"; else->"bin"
                    }
                    val random=UUID.randomUUID().toString().replace("-","").take(10)
                    added += PostingAttachment(random+"."+ext,mime,bytes)
                }.onFailure { message=it.localizedMessage }
            }
            files=files+added
        }
    }

    suspend fun persistDraftNow() {
        val id = activeDraftId
        if (paranoia || !draftReady || id == null || posted > 0) return
        val record = draftStore.save(
            board, thread, id, activeDraftTitle,
            ComposeDraftContent(comment, subject, sage, opMark), files
        )
        draftRecords = draftStore.records(board, thread)
        activeDraftTitle = record.name
    }

    suspend fun loadDraft(record: ComposeSavedDraft, mergeInitialText: Boolean = false) {
        val loaded = draftStore.loadAttachments(record)
        activeDraftId = record.id
        activeDraftTitle = record.name
        subject = record.subject
        comment = if (mergeInitialText && initialText.isNotBlank() && !record.text.contains(initialText)) {
            if (record.text.isBlank()) initialText else record.text + "\n" + initialText
        } else record.text
        sage = record.sage
        opMark = record.opMark
        files = loaded.attachments
        draftRecords = draftStore.records(board, thread)
        draftReady = true
        if (loaded.missing > 0) message = "Не удалось восстановить вложений: " + loaded.missing + ". Добавьте их заново."
    }

    suspend fun createNewDraft(text: String = "") {
        if (paranoia) {
            activeDraftId = null
            activeDraftTitle = "Черновик"
            subject = ""
            comment = text
            sage = false
            opMark = false
            files = emptyList()
            draftReady = true
            return
        }
        val record = draftStore.create(board, thread, "Черновик")
        activeDraftId = record.id
        activeDraftTitle = record.name
        subject = ""
        comment = text
        sage = false
        opMark = false
        files = emptyList()
        draftRecords = draftStore.records(board, thread)
        draftReady = true
    }
    suspend fun send(token:String, proof:Int?) {
        busy=true; message=null; canRetry=false
        try {
            when(val result=api.submit(board,thread,name,if(sage) "sage" else "",subject,comment,opMark,token,proof,files)) {
                is PostingResult.Posted -> {
                    posted = result.number
                    draftReady = false
                    val completedDraftId = activeDraftId
                    activeDraftId = null
                    if (completedDraftId != null) {
                        runCatching { draftStore.delete(completedDraftId) }
                    }
                    draftRecords = runCatching { draftStore.records(board, thread) }.getOrDefault(draftRecords)
                    prefs.edit().remove(key).remove(reviewKey).apply()
                    onPosted(result.number)
                }
                PostingResult.AcceptedWithoutNumber -> {
                    uncertain=true; prefs.edit().putBoolean(reviewKey,true).apply()
                    message="Сайт принял запрос, но не вернул номер поста. Проверьте тред перед закрытием."
                    acceptedNotice=true
                }
            }
        } catch(cancelled: CancellationException) {
            throw cancelled
        } catch(e:PostingUncertain) {
            uncertain=true; prefs.edit().putBoolean(reviewKey,true).apply(); message=e.localizedMessage
        } catch(e:Exception) {
            message=e.localizedMessage ?: "Не удалось отправить пост."
            // токен капчи уже потрачен — при повторе нужна новая
            captcha=null; captchaStep=null; captchaVisible=false; challenge=null; clicks=0
            canRetry=true
            Regex("(\\d{1,3})\\s*(?:сек|с\\b|c\\b|sec)", RegexOption.IGNORE_CASE).find(message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()?.let { cooldown=it.coerceAtMost(300) }
        }
        finally { busy=false }
    }

    LaunchedEffect(Unit) {
        if (!paranoia) {
            try {
                val records = draftStore.records(board, thread)
                val preferred = activeDraftId?.let { id -> records.firstOrNull { it.id == id } } ?: records.firstOrNull()
                if (preferred != null) {
                    loadDraft(preferred, mergeInitialText = true)
                } else {
                    val legacy = runCatching { org.json.JSONObject(prefs.getString(key, "{}") ?: "{}") }.getOrNull()
                    if (legacy != null && (legacy.optString("comment").isNotBlank() || legacy.optString("subject").isNotBlank())) {
                        name = legacy.optString("name", name)
                        val record = draftStore.create(board, thread, "Черновик")
                        val migrated = draftStore.save(
                            board, thread, record.id, record.name,
                            ComposeDraftContent(
                                legacy.optString("comment"), legacy.optString("subject"),
                                legacy.optBoolean("sage"), legacy.optBoolean("opMark")
                            ),
                            emptyList()
                        )
                        prefs.edit().remove(key).apply()
                        loadDraft(migrated, mergeInitialText = true)
                    } else {
                        createNewDraft(initialText)
                    }
                }
            } catch (error: Exception) {
                message = error.localizedMessage ?: "Не удалось загрузить черновики."
                comment = initialText
                draftReady = true
            }
        } else {
            activeDraftId = null
            comment = initialText
            draftReady = true
        }
        try {
            val start = api.beginCaptcha()
            captcha = start
            when(start) {
                is PostingCaptchaStart.Captcha -> { captchaStep = start.step; challenge = start.challenge }
                is PostingCaptchaStart.NoCaptcha -> challenge = start.challenge
            }
        } catch(cancelled: CancellationException) {
            throw cancelled
        } catch(error: Exception) {
            message = error.localizedMessage
        }
    }

    LaunchedEffect(draftReady, activeDraftId, activeDraftTitle, subject, comment, sage, opMark, files, paranoia) {
        if (!paranoia && draftReady && activeDraftId != null && posted == 0) {
            delay(600)
            runCatching { persistDraftNow() }
                .onFailure { message = it.localizedMessage ?: "Не удалось сохранить черновик." }
        }
    }

    if(acceptedNotice) AlertDialog(
        onDismissRequest={ acceptedNotice=false },
        title={ Text("Пост принят") },
        text={ Text("Двач подтвердил отправку, но не вернул номер поста. Найдите сообщение в треде вручную; повторно отправлять его не нужно.") },
        confirmButton={ TextButton(onClick={ acceptedNotice=false }) { Text("Понятно") } }
    )
    Dialog(onDismissRequest = {
        if (!busy) scope.launch {
            val result = runCatching { persistDraftNow() }
            if (result.isSuccess) onDismiss()
            else message = result.exceptionOrNull()?.localizedMessage ?: "Не удалось сохранить черновик."
        }
    }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(if(thread==0) "Новый тред /$board/" else "Ответ в /$board/",style=MaterialTheme.typography.titleLarge)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (!paranoia) TextButton(
                            onClick = {
                                scope.launch {
                                    runCatching { persistDraftNow() }.onFailure { message = it.localizedMessage }
                                    draftRecords = draftStore.records(board, thread)
                                    showDraftLibrary = true
                                }
                            },
                            enabled = !busy && draftReady
                        ) { Text("Черновики " + draftRecords.size) }
                        TextButton(onClick = {
                            scope.launch {
                                val result = runCatching { persistDraftNow() }
                                if (result.isSuccess) onDismiss()
                                else message = result.exceptionOrNull()?.localizedMessage ?: "Не удалось сохранить черновик."
                            }
                        }, enabled = !busy) { Text("Закрыть") }
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(thread==0) OutlinedTextField(subject,{subject=it},Modifier.fillMaxWidth(),label={Text("Тема (необязательно)")},singleLine=true)
                    OutlinedTextField(androidx.compose.ui.text.input.TextFieldValue(comment, commentSelection),{ comment=it.text; commentSelection=it.selection },Modifier.fillMaxWidth().heightIn(min=160.dp),label={Text("Комментарий")})
                    val totalBytes = files.sumOf { it.bytes.size.toLong() }
                    Text(
                        "${comment.length} / 15000 · файлов ${files.size} / 4 · ${"%.1f".format(totalBytes / 1048576.0)} / 40 МБ",
                        style=MaterialTheme.typography.labelSmall,
                        color = if (comment.length > 15000 || totalBytes > 40L * 1048576) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        val padding = PaddingValues(horizontal=10.dp,vertical=4.dp)
                        OutlinedButton(onClick={wrapSelection("[b]","[/b]")},contentPadding=padding) { Text("B",fontWeight=androidx.compose.ui.text.font.FontWeight.Bold) }
                        OutlinedButton(onClick={wrapSelection("[i]","[/i]")},contentPadding=padding) { Text("I",fontStyle=androidx.compose.ui.text.font.FontStyle.Italic) }
                        OutlinedButton(onClick={wrapSelection("[u]","[/u]")},contentPadding=padding) { Text("U",textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline) }
                        OutlinedButton(onClick={wrapSelection("[s]","[/s]")},contentPadding=padding) { Text("S",textDecoration=androidx.compose.ui.text.style.TextDecoration.LineThrough) }
                        OutlinedButton(onClick={wrapSelection("[spoiler]","[/spoiler]")},contentPadding=padding) { Text("Спойлер") }
                        OutlinedButton(onClick={wrapSelection("[sup]","[/sup]")},contentPadding=padding) { Text("x²") }
                        OutlinedButton(onClick={wrapSelection("[sub]","[/sub]")},contentPadding=padding) { Text("x₂") }
                        OutlinedButton(onClick={quoteLines()},contentPadding=padding) { Text(">") }
                    }
                    OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Имя (необязательно)")},singleLine=true)
                    if(thread>0) Row { Checkbox(opMark,{opMark=it}); Text("ОП треда",Modifier.padding(top=12.dp)) }
                    Row { Checkbox(sage,{sage=it}); Text("Sage",Modifier.padding(top=12.dp)) }
                    Text("Файлы (до 4, общий размер до 40 МБ)",style=MaterialTheme.typography.titleSmall)
                    files.forEach { f ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,f.id) {
                                value = if(f.mime.startsWith("image/")) withContext(kotlinx.coroutines.Dispatchers.Default) {
                                    runCatching {
                                        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                                        BitmapFactory.decodeByteArray(f.bytes,0,f.bytes.size,bounds)
                                        var sample=1
                                        while(bounds.outWidth/sample>256 || bounds.outHeight/sample>256) sample*=2
                                        BitmapFactory.decodeByteArray(f.bytes,0,f.bytes.size,BitmapFactory.Options().apply { inSampleSize=sample })?.asImageBitmap()
                                    }.getOrNull()
                                } else null
                            }
                            Box(Modifier.size(54.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
                                thumb?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop) }
                                    ?: Text(if(f.mime.startsWith("video/")) "🎞" else "📄",style=MaterialTheme.typography.titleLarge)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(f.name,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(if(f.bytes.size>=1024*1024) "%.1f МБ".format(f.bytes.size/1048576.0) else (f.bytes.size/1024).toString()+" КБ",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick={files=files-f}) { Icon(androidx.compose.material.icons.Icons.Filled.Close,contentDescription="Убрать") }
                        }
                    }
                    OutlinedButton(onClick={picker.launch(arrayOf("image/*","video/*","audio/*","application/octet-stream"))},enabled=files.size<4 && !busy) { Text("Добавить файлы") }
                    if(captchaVisible && captchaStep!=null) {
                        Text("Выберите эмодзи с картинки (нажато: $clicks)",style=MaterialTheme.typography.titleSmall)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            OutlinedButton(onClick={
                                scope.launch {
                                    busy=true; message=null
                                    try {
                                        when(val fresh=api.beginCaptcha()) {
                                            is PostingCaptchaStart.Captcha -> { captcha=fresh; captchaStep=fresh.step; challenge=fresh.challenge; clicks=0 }
                                            is PostingCaptchaStart.NoCaptcha -> { captcha=fresh; challenge=fresh.challenge; captchaStep=null; captchaVisible=false }
                                        }
                                    } catch(cancelled: CancellationException) { throw cancelled }
                                    catch(e:Exception) { message=e.localizedMessage }
                                    finally { busy=false }
                                }
                            },enabled=!busy) { Text("Новая капча") }
                            OutlinedButton(onClick={ emojiBase = 1 - emojiBase }) { Text("Нумерация: с $emojiBase") }
                        }
                        captchaStep?.image?.let { bytes ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CaptchaBitmap(bytes, 2048, Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 420.dp))
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 96.dp),
                            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 320.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(captchaStep?.keyboard.orEmpty()) { index, bytes ->
                                IconButton(onClick={
                                    scope.launch {
                                        busy=true; clicks+=1
                                        try {
                                            val (token,next)=api.clickCaptcha((captcha as? PostingCaptchaStart.Captcha)?.id ?: return@launch,index+emojiBase)
                                            if(token!=null) { captchaStep=null; captchaVisible=false; val proof=challenge?.let { api.solve(it) }; send(token,proof) }
                                            else captchaStep=next
                                        } catch(cancelled: CancellationException) {
                                            throw cancelled
                                        } catch(e: Exception) {
                                            message = e.localizedMessage ?: "Не удалось проверить CAPTCHA."
                                        } finally { busy=false }
                                    }
                                },enabled=!busy, modifier = Modifier.size(88.dp)) {
                                    CaptchaBitmap(bytes, 384, Modifier.size(72.dp))
                                }
                            }
                        }
                    } else if(captcha is PostingCaptchaStart.NoCaptcha) {
                        Text("Активная сессия пасскода: CAPTCHA не требуется.",style=MaterialTheme.typography.bodySmall)
                    } else if(captcha==null && message==null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    message?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                    if(uncertain) {
                        Text("Предыдущая отправка не подтверждена. Сначала проверьте тред — автоматический повтор заблокирован.",color=MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick={ uncertain=false; prefs.edit().remove(reviewKey).apply() },enabled=!busy) { Text("Проверил: поста нет — разрешить повтор") }
                    }
                    if(posted>0) Text("Пост опубликован: №$posted",color=MaterialTheme.colorScheme.primary)
                }
                Button(onClick={
                    scope.launch {
                        runCatching { persistDraftNow() }.onFailure { message = it.localizedMessage }
                        if(uncertain) { message="Сначала подтвердите, что предыдущего поста нет."; return@launch }
                        if(comment.isBlank() && files.isEmpty()) { message="Добавьте текст или вложение."; return@launch }
                        if(comment.length > 15000) { message="Комментарий длиннее 15000 символов."; return@launch }
                        val start=captcha
                        when(start) {
                            is PostingCaptchaStart.Captcha -> { captchaVisible=true }
                            is PostingCaptchaStart.NoCaptcha -> { val proof=start.challenge?.let { api.solve(it) }; send("",proof) }
                            null -> {
                                message=null
                                try {
                                    when(val fresh=api.beginCaptcha()) {
                                        is PostingCaptchaStart.Captcha -> { captcha=fresh; captchaStep=fresh.step; challenge=fresh.challenge; captchaVisible=true }
                                        is PostingCaptchaStart.NoCaptcha -> { captcha=fresh; challenge=fresh.challenge; send("",fresh.challenge?.let { api.solve(it) }) }
                                    }
                                } catch(e:Exception) { message=e.localizedMessage }
                            }
                        }
                    }
                },Modifier.fillMaxWidth(),enabled=!busy && posted==0 && !uncertain && cooldown==0) {
                    Text(when {
                        busy -> "Отправка…"
                        cooldown>0 -> "Повторить через $cooldown с"
                        canRetry -> "Повторить отправку"
                        else -> "Отправить"
                    })
                }
            }
        }
    }

    if (showDraftLibrary) {
        AlertDialog(
            onDismissRequest = { showDraftLibrary = false },
            title = { Text("Черновики · /" + board + "/") },
            text = {
                if (draftRecords.isEmpty()) {
                    Text("Черновиков пока нет. Нажмите «Новый черновик», чтобы создать отдельный.")
                } else {
                    Column(
                        Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        draftRecords.forEach { record ->
                            ElevatedCard {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(record.name, style = MaterialTheme.typography.titleSmall)
                                            Text(record.preview, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                            Text(
                                                android.text.format.DateUtils.getRelativeTimeSpanString(
                                                    record.updatedAt, System.currentTimeMillis(),
                                                    android.text.format.DateUtils.MINUTE_IN_MILLIS
                                                ).toString() + if (record.attachments.isNotEmpty()) " · " + record.attachments.size + " влож." else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (record.id == activeDraftId) {
                                            Text("Текущий", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                loadDraft(record)
                                                showDraftLibrary = false
                                            }
                                        }) { Text("Открыть") }
                                        TextButton(onClick = {
                                            renameTarget = record
                                            renameValue = record.name
                                            showDraftLibrary = false
                                        }) { Text("Переименовать") }
                                        TextButton(onClick = {
                                            scope.launch {
                                                if (activeDraftId == record.id) {
                                                    draftReady = false
                                                    activeDraftId = null
                                                }
                                                runCatching { draftStore.delete(record.id) }
                                                    .onFailure { message = it.localizedMessage ?: "Не удалось удалить черновик." }
                                                draftRecords = draftStore.records(board, thread)
                                                if (activeDraftId == null && !paranoia) {
                                                    val next = draftRecords.firstOrNull()
                                                    if (next != null) loadDraft(next) else createNewDraft()
                                                }
                                            }
                                        }) { Text("Удалить") }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            createNewDraft()
                            showDraftLibrary = false
                        } catch (error: Exception) {
                            message = error.localizedMessage ?: "Не удалось создать черновик."
                        }
                    }
                }, enabled = !paranoia && draftRecords.size < 50) { Text("Новый черновик") }
            },
            dismissButton = { TextButton(onClick = { showDraftLibrary = false }) { Text("Готово") } }
        )
    }

    renameTarget?.let { record ->
        AlertDialog(
            onDismissRequest = { renameTarget = null; showDraftLibrary = true },
            title = { Text("Переименовать черновик") },
            text = {
                OutlinedTextField(
                    value = renameValue, onValueChange = { renameValue = it.take(40) },
                    singleLine = true, label = { Text("Название") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val result = runCatching { draftStore.rename(record.id, renameValue) }
                        if (result.isSuccess) {
                            draftRecords = draftStore.records(board, thread)
                            if (activeDraftId == record.id) activeDraftTitle = renameValue.trim().take(40).ifBlank { "Черновик" }
                            renameTarget = null
                            showDraftLibrary = true
                        } else {
                            message = result.exceptionOrNull()?.localizedMessage ?: "Не удалось переименовать черновик."
                        }
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null; showDraftLibrary = true }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun FourChanPostingDialog(board:String,thread:Int,initialText:String,onDismiss:()->Unit,onPosted:(Int)->Unit) {
    val context=LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val draftPrefs=remember { app.chan24.android.data.SecurePrefs.open(context, "fourchan-drafts") }
    val draftKey="draft:"+board+":"+thread
    val reviewKey="uncertain:"+board+":"+thread
    val inFlightKey="submission-in-flight:"+board+":"+thread
    var submissionNeedsReview by rememberSaveable { mutableStateOf(draftPrefs.getBoolean(reviewKey,false)) }
    var submissionInProgress by remember { mutableStateOf(false) }
    var manualPostNumber by rememberSaveable(board, thread) { mutableStateOf("") }
    val submissionStarted = remember(board, thread) { AtomicBoolean(false) }
    LaunchedEffect(board,thread) { draftPrefs.edit().remove(inFlightKey).apply() }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val view=webView ?: return@rememberLauncherForActivityResult
        val callback= view.tag as? android.webkit.ValueCallback<Array<Uri>>
        callback?.onReceiveValue(uris.toTypedArray()); view.tag=null
    }
    Dialog(onDismissRequest={ if(!submissionInProgress && !submissionNeedsReview) onDismiss() },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(if(thread==0) "Новый тред /$board/ · 4chan" else "Ответ в /$board/ · 4chan",Modifier.padding(top=14.dp))
                    TextButton(onClick=onDismiss,enabled=!submissionInProgress && !submissionNeedsReview) { Text("Закрыть") }
                }
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(8.dp)) }
                AndroidView(factory = { ctx ->
                    WebView(ctx).apply {
                        webView=this
                        val defaultName = app.chan24.android.data.SecurePrefs.open(context, "app-settings").getString("fourChanPostName","").orEmpty()
                        addJavascriptInterface(object {
                            @JavascriptInterface fun saveDraft(text:String,name:String,subject:String) {
                                val settingsPrefs = app.chan24.android.data.SecurePrefs.open(context, "app-settings")
                                val boardNameKey = "fourChanBoardName:" + board
                                if (settingsPrefs.getBoolean("paranoia", false)) {
                                    draftPrefs.edit().remove(draftKey).apply()
                                    settingsPrefs.edit().remove(boardNameKey).apply()
                                    return
                                }
                                val cleanText = text.trim()
                                val cleanName = name.trim()
                                val cleanSubject = subject.trim()
                                if (cleanText.isEmpty() && cleanName.isEmpty() && cleanSubject.isEmpty()) {
                                    draftPrefs.edit().remove(draftKey).apply()
                                } else {
                                    draftPrefs.edit().putString(
                                        draftKey,
                                        org.json.JSONObject().put("text", text).put("name", name).put("subject", subject).toString()
                                    ).apply()
                                }
                                if (cleanName.isNotEmpty() && !cleanName.equals("anonymous", true)) {
                                    settingsPrefs.edit().putString(boardNameKey, cleanName).apply()
                                } else {
                                    settingsPrefs.edit().remove(boardNameKey).apply()
                                }
                            }
                        },"Chan24Android")
                        settings.javaScriptEnabled=true; settings.domStorageEnabled=true
                        settings.allowFileAccess=false; settings.allowContentAccess=true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient=object:WebChromeClient() {
                            override fun onShowFileChooser(v:WebView?, cb:android.webkit.ValueCallback<Array<Uri>>?, params:FileChooserParams?):Boolean {
                                if(this@apply.tag is android.webkit.ValueCallback<*>) (this@apply.tag as android.webkit.ValueCallback<Array<Uri>>).onReceiveValue(null)
                                this@apply.tag=cb
                                launcher.launch(arrayOf("image/*","video/*","audio/*"))
                                return true
                            }
                        }
                        webViewClient=object:WebViewClient() {
                            override fun onPageStarted(v:WebView?,url:String?,favicon:android.graphics.Bitmap?) { loading=true; error=null }
                            override fun onPageFinished(v:WebView?,url:String?) {
                                loading=false
                                var confirmedSubmission = false
                                if(submissionStarted.compareAndSet(true,false) && url!=null) {
                                    submissionInProgress=false
                                    val confirmation=FourChanSubmissionConfirmationParser.parse(url,board,thread)
                                    if(confirmation!=null) {
                                        confirmedSubmission = true
                                        submissionNeedsReview=false
                                        draftPrefs.edit().remove(reviewKey).remove(inFlightKey).remove(draftKey).apply()
                                        onPosted(confirmation.postNumber ?: confirmation.threadNumber)
                                    } else {
                                        submissionNeedsReview=true
                                        draftPrefs.edit().putBoolean(reviewKey,true).remove(inFlightKey).apply()
                                        error="4chan не подтвердил результат. Проверьте тред перед повторной отправкой."
                                    }
                                }
                                if (confirmedSubmission) return
                                val paranoia = app.chan24.android.data.SecurePrefs.open(context, "app-settings").getBoolean("paranoia", false)
                                val saved = if (paranoia) null else runCatching {
                                    org.json.JSONObject(draftPrefs.getString(draftKey, "{}") ?: "{}")
                                }.getOrNull()
                                val savedText = saved?.optString("text").orEmpty().ifBlank { initialText }
                                val savedName = saved?.optString("name").orEmpty().ifBlank {
                                    if (paranoia) defaultName else
                                        app.chan24.android.data.SecurePrefs.open(context, "app-settings").getString("fourChanBoardName:"+board,defaultName).orEmpty()
                                }
                                val savedSubject = saved?.optString("subject").orEmpty()
                                val values = org.json.JSONArray().put(savedText).put(savedName).put(savedSubject).toString()
                                val title = if(thread==0) "Start a New Thread" else "Reply"
                                val titleJson = org.json.JSONObject.quote(title)
                                val script = "(function(){if(window.__chan24ComposerOpened)return;const visible=e=>e&&e.getClientRects().length&&getComputedStyle(e).display!=='none';let f=document.querySelector('textarea[name=com],textarea#com');if(!visible(f)){const b=Array.from(document.querySelectorAll('a,button,input[type=button]')).find(e=>(e.textContent||e.value||'').replace(/[\\[\\]]/g,'').trim()==="+titleJson+");if(b)b.click();}window.__chan24ComposerOpened=true;setTimeout(function(){const v="+values+";const t=document.querySelector('textarea[name=com],textarea#com');if(t&&!t.value&&v[0]){t.value=v[0];t.dispatchEvent(new Event('input',{bubbles:true}));}const n=document.querySelector('input[name=name]');if(n&&(!n.value.trim()||n.value.trim().toLowerCase()==='anonymous')&&v[1]){n.value=v[1];n.dispatchEvent(new Event('input',{bubbles:true}));}const s=document.querySelector('input[name=sub]');if(s&&!s.value&&v[2]){s.value=v[2];s.dispatchEvent(new Event('input',{bubbles:true}));}},350);document.addEventListener('input',function(){const t=document.querySelector('textarea[name=com],textarea#com'),n=document.querySelector('input[name=name]'),s=document.querySelector('input[name=sub]');if(window.Chan24Android&&t)window.Chan24Android.saveDraft(t.value,n?n.value:'',s?s.value:'');},true);})();"
                                v?.evaluateJavascript(script,null)
                            }
                            override fun shouldInterceptRequest(v:WebView?,request:WebResourceRequest?):WebResourceResponse? {
                                val u=request?.url ?: return null
                                val isPost=FourChanPostRequestPolicy.isSubmissionRequest(u.toString(),request.method,board)
                                if(isPost) {
                                    if(draftPrefs.getBoolean(reviewKey,false)) {
                                        Handler(Looper.getMainLooper()).post {
                                            submissionInProgress=false
                                            submissionNeedsReview=true
                                            error="Повторная отправка заблокирована: сначала проверьте предыдущий результат."
                                        }
                                        return WebResourceResponse("text/plain","UTF-8",403,"Submission review required",
                                            mapOf("Cache-Control" to "no-store"),ByteArrayInputStream("Проверьте предыдущую отправку.".toByteArray()))
                                    }
                                    draftPrefs.edit().putBoolean(reviewKey,true).putBoolean(inFlightKey,true).apply()
                                    submissionStarted.set(true)
                                    Handler(Looper.getMainLooper()).post {
                                        if (submissionStarted.get()) {
                                            submissionInProgress=true
                                            submissionNeedsReview=false
                                        }
                                    }
                                }
                                return null
                            }
                            override fun shouldOverrideUrlLoading(v:WebView?,request:WebResourceRequest?):Boolean {
                                val u=request?.url ?: return false
                                return u.scheme!="https" || !(u.host=="boards.4chan.org" || u.host=="boards.4channel.org" || u.host=="sys.4chan.org" || u.host=="sys.4channel.org" || u.host=="4chan.org" || u.host=="4channel.org")
                            }
                            override fun onReceivedError(v:WebView?,req:WebResourceRequest?,e:android.webkit.WebResourceError?) {
                                if(req?.isForMainFrame==true) {
                                    loading=false
                                    if(submissionStarted.compareAndSet(true,false)) {
                                        submissionInProgress=false
                                        submissionNeedsReview=true
                                        draftPrefs.edit().putBoolean(reviewKey,true).remove(inFlightKey).apply()
                                        error="Соединение прервалось после отправки. Проверьте тред; повторная отправка заблокирована."
                                    } else error="Не удалось загрузить форму 4chan. Проверьте соединение и обновите."
                                }
                            }
                        }
                        val url=if(thread==0) "https://boards.4chan.org/$board/" else "https://boards.4chan.org/$board/thread/$thread"
                        loadUrl(url)
                    }
                }, modifier = Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.End) {
                    if(submissionInProgress) Text("Отправка…",Modifier.padding(12.dp),style=MaterialTheme.typography.labelSmall)
                    TextButton(onClick={webView?.reload()},enabled=!submissionInProgress) { Text("Обновить") }
                }
                if(submissionNeedsReview) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Проверьте результат публикации") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("4chan не подтвердил отправку. Проверьте исходный тред в браузере. Повторная отправка заблокирована до вашего решения.")
                                OutlinedTextField(
                                    value = manualPostNumber,
                                    onValueChange = { manualPostNumber = it.filter(Char::isDigit).take(12) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    label = { Text("Номер найденного поста") }
                                )
                            }
                        },
                        confirmButton = {
                            Row {
                                TextButton(onClick={
                                    val target = if(thread==0) "https://boards.4chan.org/"+board+"/" else "https://boards.4chan.org/"+board+"/thread/"+thread
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                }) { Text("Открыть тред") }
                                TextButton(onClick={
                                    val parsed = webView?.url?.let { FourChanSubmissionConfirmationParser.parse(it,board,thread) }
                                    val number = manualPostNumber.toIntOrNull()?.takeIf { it > 0 }
                                        ?: parsed?.postNumber ?: parsed?.threadNumber
                                    if (number != null) onPosted(number)
                                    draftPrefs.edit().remove(reviewKey).remove(inFlightKey).remove(draftKey).apply()
                                    submissionNeedsReview=false
                                    onDismiss()
                                }, enabled = manualPostNumber.toIntOrNull()?.let { it > 0 } == true || webView?.url?.let { FourChanSubmissionConfirmationParser.parse(it,board,thread) } != null) { Text("Пост найден — закрыть") }
                            }
                        },
                        dismissButton = {
                            TextButton(onClick={
                                draftPrefs.edit().remove(reviewKey).remove(inFlightKey).apply()
                                submissionNeedsReview=false
                                webView?.reload()
                            }) { Text("Проверил: поста нет") }
                        }
                    )
                }
            }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView?.let { view ->
                view.stopLoading()
                view.webChromeClient = null
                view.webViewClient = WebViewClient()
                view.destroy()
            }
        }
    }
}
@Composable
private fun CaptchaBitmap(bytes: ByteArray, maxDimension: Int, modifier: Modifier = Modifier) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = bytes,
        key2 = maxDimension
    ) {
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            decodeCaptchaBitmap(bytes, maxDimension)?.asImageBitmap()
        }
    }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = modifier,
            contentScale = androidx.compose.ui.layout.ContentScale.Fit
        )
    }
}

private fun decodeCaptchaBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
    if (bytes.isEmpty() || maxDimension <= 0) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
        sample *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

private fun stripPostingImageMetadata(bytes: ByteArray, mime: String): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    if(bounds.outWidth<=0 || bounds.outHeight<=0) return bytes
    var sample = 1
    while(maxOf(bounds.outWidth/sample,bounds.outHeight/sample)>4096) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val source = BitmapFactory.decodeByteArray(bytes,0,bytes.size,options) ?: return bytes
    val longest = maxOf(source.width,source.height)
    val scale = minOf(1f,2560f / longest.coerceAtLeast(1))
    val bitmap = if(scale < 1f) Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true) else source
    return try {
        val output=java.io.ByteArrayOutputStream()
        val format=if(mime=="image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        bitmap.compress(format,90,output)
        output.toByteArray().takeIf { it.isNotEmpty() } ?: bytes
    } finally {
        if(bitmap!==source) bitmap.recycle()
        source.recycle()
    }
}


internal object FourChanPostRequestPolicy {
    fun isSubmissionRequest(rawUrl: String, method: String, board: String): Boolean {
        if (!method.equals("POST", ignoreCase = true) || !board.matches(Regex("[a-zA-Z0-9]+"))) return false
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
            uri.host?.lowercase() in setOf("sys.4chan.org", "sys.4channel.org") &&
            uri.rawQuery == null && uri.rawFragment == null && uri.path == "/" + board + "/post"
    }
}

internal data class FourChanSubmissionConfirmation(val threadNumber:Int,val postNumber:Int?)

internal object FourChanSubmissionConfirmationParser {
    fun parse(rawUrl:String,board:String,originalThread:Int):FourChanSubmissionConfirmation? {
        val uri=runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val host=uri.host?.lowercase() ?: return null
        if(uri.scheme!="https" || uri.userInfo!=null || uri.port !in listOf(-1,443) ||
            host !in setOf("boards.4chan.org","boards.4channel.org") || originalThread<0) return null
        val parts=uri.path.split('/').filter { it.isNotEmpty() }
        if(parts.size<3 || parts[0]!=board || parts[1]!="thread") return null
        val number=parts[2].toIntOrNull()?.takeIf { it>0 } ?: return null
        val fragment=uri.rawFragment.orEmpty()
        val postValue=when {
            fragment.startsWith("p") || fragment.startsWith("q") -> fragment.drop(1)
            else -> fragment
        }
        val post=postValue.toIntOrNull()?.takeIf { it>0 }
        if(originalThread>0) {
            if(number!=originalThread || post==null) return null
            return FourChanSubmissionConfirmation(number,post)
        }
        return FourChanSubmissionConfirmation(number,post ?: number)
    }
}
