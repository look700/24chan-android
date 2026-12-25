package app.chan24.android.data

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
data class PostingAttachment(val name: String, val mime: String, val bytes: ByteArray)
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
        require(board.matches(Regex("[A-Za-z0-9]{1,32}")) && thread>=0) { "Некорректная доска или номер треда." }
        require(comment.length<=15000) { "Текст превышает лимит в 15000 символов." }
        require(comment.isNotBlank() || files.isNotEmpty()) { "Добавьте текст или вложение." }
        require(files.size<=4 && files.sumOf { it.bytes.size.toLong() }<=40L*1024*1024) { "Допустимо до 4 файлов общим размером до 40 МБ." }
        val allowed=setOf("image/jpeg","image/png","image/gif","image/webp","video/mp4","video/webm","video/x-matroska","video/quicktime","audio/ogg","audio/mpeg","audio/mp4","audio/wav")
        files.forEach { require(it.name.matches(Regex("[a-z0-9.-]{1,80}")) && !it.name.startsWith(".") && !it.name.contains("..") && it.mime in allowed && it.bytes.isNotEmpty()) { "Недопустимый формат или имя вложения." } }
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
        val response=try { client.newCall(req).await() } catch(e:Exception) {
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

    private suspend fun getJson(url:String):JSONObject {
        var last:Exception?=null
        repeat(3) { i ->
            try {
                val r=client.newCall(Request.Builder().url(url).header("Accept","application/json, text/plain, */*")
                    .header("X-Requested-With","XMLHttpRequest").header("Referer","https://2ch.su/").get().build()).await()
                r.use { if(it.isSuccessful) return JSONObject(it.body?.string().orEmpty())
                    if(it.code !in setOf(408,425,429,500,502,503,504)) throw PostingRejected("HTTP "+it.code) }
            } catch(e:Exception) { last=e }
            if(i<2) delay(500L shl i)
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
    suspend fun solve(c:PostingChallenge):Int?=withContext(Dispatchers.Default) {
        val p=c.template.split("%d",limit=2); val md=MessageDigest.getInstance("SHA-512")
        for(i in 0 until c.limit) if(md.digest((p[0]+i+p[1]).toByteArray()).joinToString("") { "%02x".format(it) }.equals(c.hash,true)) return@withContext i
        null
    }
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