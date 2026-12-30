package app.chan24.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.SocketTimeoutException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.min

data class HttpResult(val statusCode: Int, val body: String?, val lastModified: String?)

class HttpClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).cookieJar(CookieJar.NO_COOKIES).build()
 ) {
    @Volatile private var slowConnection = false

    fun setSlowConnection(enabled: Boolean) {
        slowConnection = enabled
        client.dispatcher.maxRequests = if (enabled) 4 else 32
        client.dispatcher.maxRequestsPerHost = if (enabled) 2 else 5
    }

    private fun activeClient(): OkHttpClient = if (slowConnection) {
        client.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    } else client

    suspend fun get(url: String): String =
        getResponse(url).let { it.body ?: throw HttpStatusException(it.statusCode) }

    suspend fun getResponse(url: String, ifModifiedSince: String? = null): HttpResult {
        val timeoutMs = if (slowConnection) 75_000L else 40_000L
        return withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host?.lowercase()
        require(uri != null && uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443) &&
            uri.rawFragment == null &&
            (host == TWO_CHAN_HOST || host == FOUR_CHAN_API_HOST)) {
            "Разрешены только HTTPS-запросы к API 2ch.su и 4chan"
        }
        val request = Request.Builder().url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", app.chan24.android.data.GenericUserAgent.VALUE)
            .apply {
                if (host == TWO_CHAN_HOST) header("Referer", "https://2ch.su/")
                if (host == FOUR_CHAN_API_HOST) header("Referer", "https://boards.4chan.org/")
                if (host == FOUR_CHAN_API_HOST && !ifModifiedSince.isNullOrBlank()) {
                    header("If-Modified-Since", ifModifiedSince)
                }
            }.get().build()

        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                execute(request).use { response ->
                    val modified = resolveLastModified(response.code, response.header("Last-Modified"), ifModifiedSince)
                    if (response.code == 304) return@withContext HttpResult(304, null, modified)
                    if (response.isSuccessful) {
                        val body = response.body ?: throw EmptyHttpResponseException()
                        if (body.contentLength() > MAX_RESPONSE_BYTES) throw ResponseTooLargeException()
                        val bytes = body.byteStream().use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8 * 1024)
                            var total = 0
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > MAX_RESPONSE_BYTES) throw ResponseTooLargeException()
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray()
                        }
                        if (bytes.isEmpty()) throw EmptyHttpResponseException()
                        return@withContext HttpResult(response.code, String(bytes, Charsets.UTF_8), modified)
                    }
                    if (response.code !in RETRYABLE || attempt == MAX_ATTEMPTS - 1) {
                        AppLog.add("Сеть", "HTTP ${response.code} · ${host}${uri?.path.orEmpty()}")
                        throw HttpStatusException(response.code)
                    }
                    val wait = response.header("Retry-After")?.let(::parseRetryAfter)
                        ?.coerceIn(0.0, 30.0) ?: backoff(attempt)
                    delay((wait * 1000).toLong())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: EmptyHttpResponseException) {
                throw error
            } catch (error: ResponseTooLargeException) {
                throw error
            } catch (error: HttpStatusException) {
                throw error
            } catch (error: IOException) {
                if (attempt == MAX_ATTEMPTS - 1) {
                    AppLog.add("Сеть", "${error.javaClass.simpleName} · ${host}${uri?.path.orEmpty()}")
                    throw error
                }
                delay((backoff(attempt) * 1000).toLong())
            }
        }
        throw IOException("Сетевая ошибка")
            }
        } ?: throw SocketTimeoutException("Превышено время ожидания ответа сервера")
    }

    private suspend fun execute(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = activeClient().newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }

    private fun parseRetryAfter(value: String): Double? {
        value.toDoubleOrNull()?.takeIf { it >= 0 }?.let { return it }
        return runCatching {
            val date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
            (date.toInstant().toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0) / 1000.0
        }.getOrNull()
    }
    private fun backoff(attempt: Int) =
        if (slowConnection) min(1.0 * (1 shl attempt), 8.0) else min(0.5 * (1 shl attempt), 4.0)

    companion object {
        const val TWO_CHAN_HOST = "2ch.su"
        const val FOUR_CHAN_API_HOST = "a.4cdn.org"
        private const val MAX_ATTEMPTS = 3
        private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
        private val RETRYABLE = setOf(408, 425, 429, 500, 502, 503, 504)
    }
}
/**
 * A previous validator is reusable only for 304 responses. A successful 200 without
 * Last-Modified must clear the old value rather than treating it as current metadata.
 */
internal fun resolveLastModified(statusCode: Int, responseLastModified: String?, requestedLastModified: String?): String? =
    responseLastModified ?: if (statusCode == 304) requestedLastModified else null

class HttpStatusException(val statusCode: Int) : IOException("Сервер вернул HTTP $statusCode")
class ResponseTooLargeException : IOException("Ответ сервера превышает допустимый размер")

class EmptyHttpResponseException : IOException("Сервер вернул пустой ответ")
