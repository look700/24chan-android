package app.chan24.android.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Online Google Translate web endpoint; works on Android 8+ without language-pack downloads. */
internal object PostTranslator {
    private const val ENDPOINT = "https://translate.googleapis.com/translate_a/single"
    private const val MAX_QUERY_CHARS = 3500
    private val requestSlots = Semaphore(permits = 3)
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun translate(requests: List<TranslationText>): Map<String, String> {
        if (requests.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(requests.size)
        requests.chunked(24).forEach { batch ->
            val translated = coroutineScope {
                batch.map { item ->
                    async {
                        requestSlots.withPermit {
                            val value = splitText(item.value).map { translateChunk(it) }.joinToString("").trim()
                            if (value.isBlank()) throw IOException("Переводчик вернул пустой текст.")
                            item.id to value
                        }
                    }
                }.awaitAll()
            }
            result.putAll(translated)
        }
        return result
    }

    private suspend fun translateChunk(text: String): String {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                val url = ENDPOINT.toHttpUrl().newBuilder()
                    .addQueryParameter("client", "gtx")
                    .addQueryParameter("sl", "auto")
                    .addQueryParameter("tl", "ru")
                    .addQueryParameter("dt", "t")
                    .addQueryParameter("q", text)
                    .build()
                val request = Request.Builder().url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    .get().build()
                val response = client.newCall(request).awaitResponse()
                response.use {
                    if (it.code == 429 || it.code in 500..599) {
                        throw RetryableTranslationException("Сервис перевода временно ограничил запросы (HTTP ${it.code}).")
                    }
                    if (!it.isSuccessful) throw IOException("Сервис перевода вернул HTTP ${it.code}.")
                    val body = it.body?.string().orEmpty()
                    if (body.isBlank() || body.length > 1_000_000) {
                        throw IOException("Сервис перевода вернул некорректный ответ.")
                    }
                    return parseResponse(body)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: RetryableTranslationException) {
                lastError = error
                if (attempt < 2) delay(700L * (attempt + 1))
            } catch (error: IOException) {
                lastError = error
                if (attempt < 2) delay(450L * (attempt + 1))
            }
        }
        throw IOException(lastError?.message ?: "Не удалось связаться с сервисом перевода.", lastError)
    }

    internal fun parseResponse(json: String): String {
        val root = JSONArray(json)
        val sentences = root.optJSONArray(0)
            ?: throw IOException("Сервис перевода вернул неизвестный формат.")
        return buildString {
            for (index in 0 until sentences.length()) {
                val sentence = sentences.optJSONArray(index) ?: continue
                val translated = sentence.optString(0)
                if (translated != "null") append(translated)
            }
        }.takeIf { it.isNotBlank() } ?: throw IOException("Сервис перевода не вернул текст.")
    }

    private fun splitText(value: String): List<String> {
        if (value.length <= MAX_QUERY_CHARS) return listOf(value)
        val result = ArrayList<String>()
        var start = 0
        while (start < value.length) {
            var end = minOf(start + MAX_QUERY_CHARS, value.length)
            if (end < value.length) {
                val boundary = value.lastIndexOfAny(charArrayOf('\n', ' ', '.', ',', '!', '?', ';', ':'), end)
                if (boundary > start + MAX_QUERY_CHARS / 2) end = boundary + 1
            }
            if (end < value.length && end > start && Character.isHighSurrogate(value[end - 1]) &&
                Character.isLowSurrogate(value[end])) end--
            if (end <= start) end = minOf(start + MAX_QUERY_CHARS, value.length)
            result += value.substring(start, end)
            start = end
        }
        return result
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }

    private class RetryableTranslationException(message: String) : IOException(message)
}
