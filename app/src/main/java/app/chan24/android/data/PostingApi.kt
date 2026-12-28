package app.chan24.android.data

import android.net.Uri
import android.content.Context
import android.util.Base64
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PostingCaptchaStep(val image: ByteArray?, val keyboard: List<ByteArray>)
data class PostingChallenge(val hash: String, val template: String, val limit: Int)
sealed interface PostingCaptchaStart {
    data class Captcha(val id: String, val step: PostingCaptchaStep, val challenge: PostingChallenge?) : PostingCaptchaStart
    data class NoCaptcha(val challenge: PostingChallenge?) : PostingCaptchaStart
}
data class PostingAttachment(
    val name: String,
    val mime: String,
    val bytes: ByteArray,
    val id: String = java.util.UUID.randomUUID().toString()
)
sealed interface PostingResult {
    data class Posted(val number: Int) : PostingResult
    data object AcceptedWithoutNumber : PostingResult
}
class PostingRejected(message: String) : IOException(message)
class PostingUncertain(message: String) : IOException(message)

private class PostingCookieJar(context: Context) : CookieJar {
    private val prefs = context.getSharedPreferences("posting-cookies", Context.MODE_PRIVATE)
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val all = load().filterNot { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }.toMutableList()
        all.addAll(cookies.filter { it.expiresAt > System.currentTimeMillis() && allowed(it.domain) })
        val array = JSONArray()
        all.forEach { c ->
            array.put(JSONObject().put("n",c.name).put("v",c.value).put("d",c.domain).put("p",c.path)
                .put("e",c.expiresAt).put("s",c.secure).put("h",c.httpOnly).put("o",c.hostOnly))
        }
        prefs.edit().putString("cookies",array.toString()).apply()
    }
    @Synchronized override fun loadForRequest(url: HttpUrl) =
        load().filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
    @Synchronized fun clear() { prefs.edit().remove("cookies").apply() }
    private fun load(): List<Cookie> = runCatching {
        val a = JSONArray(prefs.getString("cookies","[]"))
        (0 until a.length()).mapNotNull { i ->
            val o=a.getJSONObject(i); val b=Cookie.Builder().name(o.getString("n")).value(o.getString("v"))
                .path(o.optString("p","/")).expiresAt(o.optLong("e",0))
            val d=o.getString("d"); if(o.optBoolean("o")) b.hostOnlyDomain(d) else b.domain(d)
            if(o.optBoolean("s")) b.secure(); if(o.optBoolean("h")) b.httpOnly()
            b.build().takeIf { allowed(it.domain) }
        }
    }.getOrDefault(emptyList())
    private fun allowed(d:String)=d=="2ch.su" || d.endsWith(".2ch.su")
}

internal object PostingValidation {
    private val allowedMimes = setOf(
        "image/jpeg", "image/png", "image/gif", "image/webp",
        "video/mp4", "video/webm", "video/x-matroska", "video/quicktime",
        "audio/ogg", "audio/mpeg", "audio/mp4", "audio/wav"
    )
    const val MAX_COMMENT_CHARS = 15_000
    const val MAX_FILES = 4
    const val MAX_TOTAL_BYTES = 40L * 1024 * 1024

    fun validate(board: String, thread: Int, comment: String, files: List<PostingAttachment>) {
        if (!board.matches(Regex("[A-Za-z0-9]{1,32}")) || thread < 0) {
            throw PostingRejected("Некорректная доска или номер треда.")
        }
        if (comment.length > MAX_COMMENT_CHARS) {
            throw PostingRejected("Текст превышает лимит в " + MAX_COMMENT_CHARS + " символов.")
        }
        if (comment.isBlank() && files.isEmpty()) {
            throw PostingRejected("Добавьте текст или вложение.")
        }
        if (files.size > MAX_FILES) {
            throw PostingRejected("Допустимо не более " + MAX_FILES + " файлов.")
        }
        var total = 0L
        files.forEach { file ->
            if (!file.name.matches(Regex("[a-z0-9.-]{1,80}")) ||
                file.name.startsWith(".") || file.name.contains("..") ||
                file.mime !in allowedMimes || file.bytes.isEmpty()
            ) {
                throw PostingRejected("Недопустимый формат, имя или пустое вложение.")
            }
            total += file.bytes.size.toLong()
            if (total > MAX_TOTAL_BYTES) {
                throw PostingRejected("Общий размер вложений не должен превышать 40 МБ.")
            }
        }
    }
}

internal object PostingChallengeSolver {
    suspend fun solve(challenge: PostingChallenge): Int? = withContext(Dispatchers.Default) {
        val marker = challenge.template.indexOf("%d")
        if (marker < 0) return@withContext null
        val prefix = challenge.template.substring(0, marker)
        val suffix = challenge.template.substring(marker + 2)
        val target = challenge.hash.lowercase()
        val limit = challenge.limit.coerceIn(1, 100_000)
        val digest = MessageDigest.getInstance("SHA-512")
        val coroutine = currentCoroutineContext()
        for (candidate in 0 until limit) {
            if ((candidate and 0xFF) == 0) coroutine.ensureActive()
            val hash = digest.digest((prefix + candidate + suffix).toByteArray())
                .joinToString("") { "%02x".format(it) }
            if (hash == target) return@withContext candidate
        }
        null
    }
}

class PostingApi(context: Context) {
    private val cookies=PostingCookieJar(context.applicationContext)
    private val client=OkHttpClient.Builder().cookieJar(cookies).connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(45,TimeUnit.SECONDS).writeTimeout(180,TimeUnit.SECONDS).callTimeout(190,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    suspend fun beginCaptcha(): PostingCaptchaStart {
        val o=getJson("https://2ch.su/api/captcha/emoji/id")
        val challenge=parseChallenge(o)
        when(o.optInt("result",-1)) {
            2 -> return PostingCaptchaStart.NoCaptcha(challenge)
            3 -> throw PostingRejected("Пасскод истёк. Войдите заново в Настройки → Постинг.")
            1 -> Unit
            else -> throw PostingRejected("Капча не выдана: "+o.toString().take(400))
        }
        val id=o.optString("id")
        if(id.isBlank()) throw PostingRejected("Сервер не выдал идентификатор капчи.")
        val show=getJson("https://2ch.su/api/captcha/emoji/show?id="+java.net.URLEncoder.encode(id,"UTF-8"))
        return PostingCaptchaStart.Captcha(id,parseStep(show) ?: throw PostingRejected("Не удалось разобрать капчу."),challenge)
    }

    suspend fun clickCaptcha(id:String,number:Int): Pair<String?,PostingCaptchaStep?> {
        val body=JSONObject().put("captchaTokenID",id).put("emojiNumber",number).toString().toRequestBody("application/json".toMediaType())
        val o=postJson("https://2ch.su/api/captcha/emoji/click",body)
        val token=o.optString("success").takeIf { it.isNotBlank() }
        return if(token!=null) token to null else null to (parseStep(o) ?: throw PostingRejected("Ответ капчи: "+o.toString().take(400)))
    }

    suspend fun passLogin(code:String) {
        val body=FormBody.Builder().add("passcode",code).build()
        val o=postJson("https://2ch.su/user/passlogin?json=1",body)
        if(o.optInt("result")!=1) throw PostingRejected(errorText(o))
    }
    suspend fun passSessionActive():Boolean = try { beginCaptcha() is PostingCaptchaStart.NoCaptcha }
        catch(e:PostingRejected) { if(e.message.orEmpty().contains("Пасскод истёк")) false else throw e }
    fun logout()=cookies.clear()

    suspend fun submit(board:String,thread:Int,name:String,email:String,subject:String,comment:String,opMark:Boolean,
        captchaToken:String,challenge:Int?,files:List<PostingAttachment>):PostingResult {
        PostingValidation.validate(board, thread, comment, files)
        val form=MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("task","post").addFormDataPart("board",board).addFormDataPart("thread",thread.toString())
            .addFormDataPart("usercode","").addFormDataPart("code","").addFormDataPart("captcha_type","emoji_captcha")
            .addFormDataPart("email",email).addFormDataPart("name",name).addFormDataPart("subject",subject)
            .addFormDataPart("comment",comment).addFormDataPart("emoji_captcha_id",captchaToken)
            .addFormDataPart("sticker0","").addFormDataPart("makaba_id","").addFormDataPart("makaba_answer","")
        if(opMark) form.addFormDataPart("op_mark","1")
        if(challenge!=null) form.addFormDataPart("2ch_challenge",challenge.toString())
        files.forEach { f -> form.addFormDataPart("file[]",f.name,f.bytes.toRequestBody(f.mime.toMediaType())) }
        val ref=if(thread==0) "https://2ch.su/"+board+"/" else "https://2ch.su/"+board+"/res/"+thread+".html"
        val req=Request.Builder().url("https://2ch.su/user/posting?nc=1")
            .header("Accept","application/json, text/plain, */*").header("X-Requested-With","XMLHttpRequest")
            .header("Origin","https://2ch.su").header("Referer",ref).post(form.build()).build()
        val response=try { client.newCall(req).await() }
        catch(cancelled: CancellationException) { throw cancelled }
        catch(e:Exception) {
            throw PostingUncertain("Нет подтверждения отправки. Проверьте тред перед повтором: "+(e.localizedMessage ?: "сетевая ошибка"))
        }
        response.use {
            val text=it.body?.string().orEmpty(); val obj=runCatching { JSONObject(text) }.getOrNull()
            if(obj!=null && (obj.optInt("result")==1 || obj.optString("result")=="1")) {
                val n=obj.optInt("num",obj.optInt("thread",0))
                return if(n>0) PostingResult.Posted(n) else PostingResult.AcceptedWithoutNumber
            }
            if(it.code in 400..499 && it.code !in setOf(408,409,425))
                throw PostingRejected(obj?.let(::errorText) ?: "Сайт отклонил публикацию (HTTP "+it.code+").")
            if(!it.isSuccessful || obj==null) throw PostingUncertain("Сервер не подтвердил публикацию. Проверьте тред перед повтором.")
            throw PostingRejected(errorText(obj))
        }
    }

    /** Outcome of a 2ch like/dislike request. */
    sealed interface VoteResult { data object Accepted : VoteResult; data object AlreadyVoted : VoteResult; data class Rejected(val message: String) : VoteResult }

    /**
     * 2ch like/dislike. The endpoint is a GET that changes server state, so it is sent once
     * without the retry logic used for reads (iOS API.vote does the same).
     */
    suspend fun vote(board: String, post: Int, dislike: Boolean): VoteResult {
        val url = Uri.parse("https://2ch.su/api/" + (if (dislike) "dislike" else "like")).buildUpon()
            .appendQueryParameter("board", board).appendQueryParameter("num", post.toString()).build().toString()
        val response = client.newCall(Request.Builder().url(url).header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest").header("Referer", "https://2ch.su/").get().build()).await()
        response.use {
            if (!it.isSuccessful) throw PostingRejected("HTTP " + it.code)
            val json = JSONObject(it.body?.string().orEmpty())
            if (json.optInt("result", 0) == 1) return VoteResult.Accepted
            val error = json.optJSONObject("error")
            if (error?.optInt("code") == -4) return VoteResult.AlreadyVoted
            return VoteResult.Rejected(error?.optString("message").orEmpty().ifBlank { "Сервер отклонил голос." })
        }
    }

    private suspend fun getJson(url:String):JSONObject {
        var last:Exception?=null
        repeat(3) { attempt ->
            try {
                val response=client.newCall(Request.Builder().url(url).header("Accept","application/json, text/plain, */*")
                    .header("X-Requested-With","XMLHttpRequest").header("Referer","https://2ch.su/").get().build()).await()
                response.use {
                    val body=it.body?.string().orEmpty()
                    if(it.isSuccessful) return JSONObject(body)
                    if(it.code !in setOf(408,425,429,500,502,503,504)) throw PostingRejected("HTTP "+it.code)
                    last=IOException("HTTP "+it.code)
                }
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(rejected: PostingRejected) {
                throw rejected
            } catch(e:Exception) {
                last=e
            }
            if(attempt<2) delay(500L shl attempt)
        }
        throw PostingRejected("Не удалось получить капчу: "+(last?.localizedMessage ?: "ошибка сервера"))
    }
    private suspend fun postJson(url:String,body:okhttp3.RequestBody):JSONObject {
        val r=client.newCall(Request.Builder().url(url).header("Accept","application/json, text/plain, */*")
            .header("X-Requested-With","XMLHttpRequest").header("Origin","https://2ch.su").post(body).build()).await()
        r.use { val text=it.body?.string().orEmpty(); if(!it.isSuccessful) throw PostingRejected("HTTP "+it.code); return JSONObject(text) }
    }
    private fun parseStep(o:JSONObject):PostingCaptchaStep? {
        val keys=mutableListOf<ByteArray>(); val a=o.optJSONArray("keyboard")
        if(a!=null) for(i in 0 until a.length()) {
            val item=a.opt(i); val raw=if(item is String) item else if(item is JSONObject) longest(item) else null
            raw?.let(::decode)?.let(keys::add)
        }
        val image=longest(o,"keyboard")?.let(::decode)
        if(image==null && keys.isEmpty()) return null
        return PostingCaptchaStep(image,keys)
    }
    private fun longest(o:JSONObject,skip:String?=null):String? {
        var best:String?=null; val it=o.keys()
        while(it.hasNext()) { val k=it.next(); if(k==skip) continue
            val v=o.opt(k); val s=when(v) { is String->v; is JSONObject->longest(v); else->null }
            if(s!=null && s.length>(best?.length ?: 0)) best=s
        }
        return best?.takeIf { it.length>1000 }
    }
    private fun decode(s:String):ByteArray?=runCatching { Base64.decode(s.substringAfter("base64,",s),Base64.DEFAULT) }.getOrNull()
    private fun parseChallenge(o:JSONObject):PostingChallenge? {
        val c=o.optJSONObject("challenge") ?: return null
        val h=c.optString("hash"); val t=c.optString("template")
        if(h.isBlank() || !t.contains("%d")) return null
        return PostingChallenge(h,t,c.optInt("limit",20000).coerceIn(1,100000))
    }
    suspend fun solve(c:PostingChallenge):Int? = PostingChallengeSolver.solve(c)
    private fun errorText(o:JSONObject):String=o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        ?: o.optString("message").takeIf { it.isNotBlank() } ?: o.optString("error").takeIf { it.isNotBlank() }
        ?: "Сайт отклонил запрос: "+o.toString().take(400)
    private suspend fun Call.await():Response=suspendCancellableCoroutine { c ->
        enqueue(object:Callback {
            override fun onFailure(call:Call,e:IOException) { if(c.isActive) c.resumeWithException(e) }
            override fun onResponse(call:Call,response:Response) { if(c.isActive) c.resume(response) else response.close() }
        })
        c.invokeOnCancellation { cancel() }
    }
}