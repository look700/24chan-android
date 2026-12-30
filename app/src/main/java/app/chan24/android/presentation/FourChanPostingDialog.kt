package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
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
internal fun FourChanPostingDialog(board:String,thread:Int,initialText:String,onDismiss:()->Unit,onPosted:(Int)->Unit) {
    val context=LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val draftPrefs=remember { SecurePrefs.open(context, "fourchan-drafts") }
    val draftKey="draft:"+board+":"+thread
    val reviewKey="uncertain:"+board+":"+thread
    val inFlightKey="submission-in-flight:"+board+":"+thread
    var submissionNeedsReview by rememberSaveable { mutableStateOf(draftPrefs.getBoolean(reviewKey,false)) }
    var submissionInProgress by remember { mutableStateOf(false) }
    val savedMediaStore = remember { SavedMediaStore.getInstance(context) }
    var showSavedMediaPicker by remember { mutableStateOf(false) }
    var pendingSavedMediaUri by remember { mutableStateOf<Uri?>(null) }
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
                        val defaultName = SecurePrefs.open(context, "app-settings").getString("fourChanPostName","").orEmpty()
                        addJavascriptInterface(object {
                            @JavascriptInterface fun saveDraft(text:String,name:String,subject:String) {
                                val settingsPrefs = SecurePrefs.open(context, "app-settings")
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
                                val savedUri = pendingSavedMediaUri
                                if (savedUri != null) {
                                    pendingSavedMediaUri = null
                                    cb?.onReceiveValue(arrayOf(savedUri))
                                    this@apply.tag = null
                                } else {
                                    launcher.launch(arrayOf("image/*","video/*","audio/*"))
                                }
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
                                val paranoia = SecurePrefs.open(context, "app-settings").getBoolean("paranoia", false)
                                val saved = if (paranoia) null else runCatching {
                                    org.json.JSONObject(draftPrefs.getString(draftKey, "{}") ?: "{}")
                                }.getOrNull()
                                val savedText = saved?.optString("text").orEmpty().ifBlank { initialText }
                                val savedName = saved?.optString("name").orEmpty().ifBlank {
                                    if (paranoia) defaultName else
                                        SecurePrefs.open(context, "app-settings").getString("fourChanBoardName:"+board,defaultName).orEmpty()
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
                    TextButton(onClick={ showSavedMediaPicker = true },enabled=!submissionInProgress && !loading) { Text("Из медиатеки") }
                    TextButton(onClick={webView?.reload()},enabled=!submissionInProgress) { Text("Обновить") }
                }
                if (showSavedMediaPicker) {
                    SavedMediaPickerDialog(
                        store = savedMediaStore,
                        onDismiss = { showSavedMediaPicker = false },
                        onSelected = { entry ->
                            showSavedMediaPicker = false
                            runCatching {
                                val local = savedMediaStore.localFile(entry.boardId, entry.path)
                                    ?: throw IllegalStateException("Локальный файл больше недоступен.")
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    context, context.packageName + ".fileprovider", local
                                )
                                context.grantUriPermission(context.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                pendingSavedMediaUri = uri
                                val view = webView ?: throw IllegalStateException("Форма публикации ещё не готова.")
                                view.evaluateJavascript("""(function(){var input=document.querySelector("input[type=file]");if(input){input.click();return true;}return false;})()""") { result ->
                                    if (result != "true") {
                                        pendingSavedMediaUri = null
                                        error = "Не удалось открыть поле вложения на 4chan. Сначала нажмите кнопку добавления файла в форме."
                                    }
                                }
                            }.onFailure { error = it.localizedMessage ?: "Не удалось добавить файл." }
                        }
                    )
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
