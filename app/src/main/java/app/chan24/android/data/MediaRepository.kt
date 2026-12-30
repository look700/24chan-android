package app.chan24.android.data

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.HttpUrl
import okhttp3.Callback
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Bounded thumbnail cache and downloader. Requests are keyed by their validated URL;
 * concurrent callers share one network operation and redirects are never followed.
 */
class MediaRepository(context: Context) {
    private val cacheDirectory = File(context.cacheDir, "media-thumbnails").apply { mkdirs() }
    private val appSettings = SecurePrefs.open(context, "app-settings")
    private val archiveStore = OfflineArchiveStore.getInstance(context)
    private val savedMediaStore = SavedMediaStore.getInstance(context)
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchSemaphore = Semaphore(permits = 4)
    private val inFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ByteArray>>()
    private val memory = object : LruCache<String, ByteArray>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    fun trimMemory(level: Int) {
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> memory.evictAll()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                memory.trimToSize(8 * 1024 * 1024)
        }
    }

    suspend fun loadThumbnail(boardId: String, path: String): ByteArray {
        try {
            return loadAsset(boardId, path, MAX_THUMBNAIL_BYTES, "thumbnail")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (thumbnailFailure: Exception) {
            val originalPath = originalForThumbnail(boardId, path) ?: throw thumbnailFailure
            return try {
                loadAsset(boardId, originalPath, MAX_ORIGINAL_BYTES, "original")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw thumbnailFailure
            }
        }
    }

    suspend fun loadOriginal(boardId: String, path: String): ByteArray =
        loadAsset(boardId, path, MAX_ORIGINAL_BYTES, "original")

    /** Returns the validated original (not its thumbnail) URL for media playback. */
    fun resolveMediaUrl(boardId: String, path: String): String? =
        MediaUrlResolver.resolve(boardId, path)?.toString()

    fun localOriginalFile(boardId: String, path: String): File? {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return null
        savedMediaStore.localFile(boardId, path)?.let { return it }
        archiveStore.localMediaFile(boardId, path)?.let { return it }
        if (diskCacheBlocked()) return null
        val file = cacheFile("original|" + url.toString())
        return file.takeIf { it.isFile && it.length() in 1..MAX_ORIGINAL_BYTES.toLong() }
    }

    /**
     * Streams an uncached original to a short-lived file for video poster extraction.
     * Unlike loadOriginal(), this never creates a full-size in-memory ByteArray.
     * The caller owns the returned file and must delete it after use.
     */
    suspend fun downloadOriginalPreviewFile(boardId: String, path: String): File =
        withContext(Dispatchers.IO) {
            val url = MediaUrlResolver.resolve(boardId, path)
                ?: throw IOException("Недопустимый адрес вложения")
            val extension = url.pathSegments.lastOrNull()
                ?.substringAfterLast('.', "bin")
                ?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
                ?: "bin"
            val temporary = File.createTempFile("24chan-video-preview-", ".$extension", cacheDirectory)
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "*/*")
                    .header("User-Agent", GenericUserAgent.VALUE)
                    .header("Referer", mediaReferer(boardId))
                    .get()
                    .build()
                executeCancellable(request).use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Не удалось загрузить медиа (HTTP " + response.code + ")")
                    }
                    val body = response.body ?: throw IOException("Пустой ответ с медиа")
                    if (body.contentLength() > MAX_ORIGINAL_BYTES.toLong()) {
                        throw IOException("Файл слишком большой")
                    }
                    var total = 0L
                    body.byteStream().use { input ->
                        temporary.outputStream().buffered().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > MAX_ORIGINAL_BYTES) throw IOException("Файл слишком большой")
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    if (total <= 0L) throw IOException("Пустой ответ с медиа")
                }
                temporary
            } catch (cancelled: CancellationException) {
                temporary.delete()
                throw cancelled
            } catch (error: Exception) {
                temporary.delete()
                throw error
            }
        }

    suspend fun downloadOriginalToFile(
        boardId: String,
        path: String,
        destination: File,
        onProgress: suspend (downloadedBytes: Long, expectedBytes: Long) -> Unit = { _, _ -> },
        checkpoint: suspend () -> Unit = {}
    ): Long = withContext(Dispatchers.IO) {
        val url = MediaUrlResolver.resolve(boardId, path)
            ?: throw IOException("Недопустимый адрес вложения")
        val temporary = File(destination.parentFile, destination.name + ".part")
        try {
            val request = Request.Builder().url(url)
                .header("Accept", "*/*")
                .header("User-Agent", GenericUserAgent.VALUE)
                .header("Referer", mediaReferer(boardId)).get().build()
            executeCancellable(request).use { response ->
                if (!response.isSuccessful) throw IOException("Не удалось загрузить медиа (HTTP " + response.code + ")")
                val body = response.body ?: throw IOException("Пустой ответ с медиа")
                val expected = body.contentLength().coerceAtLeast(0L)
                if (expected > MAX_ORIGINAL_BYTES.toLong()) throw IOException("Файл слишком большой")
                var total = 0L
                body.byteStream().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            checkpoint()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_ORIGINAL_BYTES) throw IOException("Файл слишком большой")
                            output.write(buffer, 0, count)
                            onProgress(total, expected)
                        }
                    }
                }
                if (total <= 0L) throw IOException("Пустой ответ с медиа")
                destination.delete()
                if (!temporary.renameTo(destination)) throw IOException("Не удалось подготовить загруженный файл")
                total
            }
        } catch (cancelled: CancellationException) {
            temporary.delete(); destination.delete(); throw cancelled
        } catch (error: Exception) {
            temporary.delete(); destination.delete(); throw error
        }
    }

    fun playbackCallFactory(boardId: String): okhttp3.Call.Factory =
        client.newBuilder().addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Referer", mediaReferer(boardId))
                .build()
            chain.proceed(request)
        }.build()

    fun isOriginalCached(boardId: String, path: String): Boolean {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return false
        val key = "original|" + url.toString()
        memory.get(key)?.let { if (it.isNotEmpty()) return true }
        if (diskCacheBlocked()) return false
        val file = cacheFile(key)
        return file.isFile && file.length() in 1..MAX_ORIGINAL_BYTES.toLong()
    }

    private fun originalForThumbnail(boardId: String, path: String): String? {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return null
        val segments = url.pathSegments
        val thumbIndex = segments.indexOf("thumb")
        if (thumbIndex >= 0) {
            return url.newBuilder().setPathSegment(thumbIndex, "src").build().toString()
        }

        if (boardId.startsWith("4:")) {
            val fileIndex = segments.lastIndex
            val fileName = segments.getOrNull(fileIndex) ?: return null
            val extensionIndex = fileName.lastIndexOf('.')
            if (extensionIndex > 1 && fileName.substring(0, extensionIndex).endsWith("s")) {
                val originalName = fileName.substring(0, extensionIndex - 1) +
                    fileName.substring(extensionIndex)
                return url.newBuilder().setPathSegment(fileIndex, originalName).build().toString()
            }
        }
        return null
    }

    private suspend fun loadAsset(boardId: String, path: String, maxBytes: Int, variant: String): ByteArray {
        val url = MediaUrlResolver.resolve(boardId, path)
            ?: throw IOException("Недопустимый адрес вложения")
        val key = variant + "|" + url.toString()
        memory.get(key)?.let { return it }
        if (variant == "original") {
            val savedBytes = withContext(Dispatchers.IO) {
                savedMediaStore.localFile(boardId, path)?.let { savedFile ->
                    runCatching { savedFile.readBytes() }.getOrNull()
                }
            }
            if (savedBytes != null && savedBytes.isNotEmpty() && savedBytes.size <= maxBytes) {
                memory.put(key, savedBytes)
                return savedBytes
            }
            val archived = archiveStore.readMedia(boardId, path)
            if (archived != null) {
                memory.put(key, archived)
                return archived
            }
        }

        val disk = withContext(Dispatchers.IO) { readDisk(key) }
        if (disk != null) {
            memory.put(key, disk)
            return disk
        }

        val created = scope.async(start = CoroutineStart.LAZY) {
            fetchAndCache(key, url.toString(), maxBytes, requireImage = variant == "thumbnail", referer = mediaReferer(boardId))
        }
        val existing = inFlight.putIfAbsent(key, created)
        val request = existing ?: created
        if (existing != null) {
            created.cancel()
        } else {
            created.invokeOnCompletion { inFlight.remove(key, created) }
            created.start()
        }
        return request.await().also { memory.put(key, it) }
    }

    private suspend fun fetchAndCache(
        key: String,
        url: String,
        maxBytes: Int,
        requireImage: Boolean,
        referer: String
    ): ByteArray = fetchSemaphore.withPermit {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", if (requireImage) "image/avif,image/webp,image/apng,image/*" else "*/*")
                .header("User-Agent", app.chan24.android.data.GenericUserAgent.VALUE)
                .header("Referer", referer)
                .get()
                .build()

            executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Не удалось загрузить медиа (HTTP " + response.code + ")")
        }
                val body = response.body ?: throw IOException("Пустой ответ с медиа")
                if (body.contentLength() > maxBytes.toLong()) throw IOException("Файл слишком большой")
                val mime = body.contentType()?.type
                if (requireImage && mime != null && mime != "image") {
                    throw IOException("Сервер вернул не изображение")
    }
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            body.byteStream().use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) throw IOException("Файл слишком большой")
                    output.write(buffer, 0, count)
                }
            }
            val bytes = output.toByteArray()
            if (bytes.isEmpty()) throw IOException("Пустой ответ с медиа")
            writeDisk(key, bytes)
            bytes
        }
        }
    }

    private suspend fun executeCancellable(request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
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

    private fun diskCacheBlocked(): Boolean =
        appSettings.getBoolean("paranoia", false) || appSettings.getBoolean("paranoia_cleanup_pending", false)

    private fun mediaReferer(boardId: String): String =
        if (boardId.startsWith("4:")) {
            "https://boards.4chan.org/${boardId.removePrefix("4:")}/"
        } else {
            "https://2ch.su/"
        }

    private fun cacheFile(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        return File(cacheDirectory, digest + ".img")
    }

    private fun readDisk(key: String): ByteArray? {
        if (diskCacheBlocked()) return null
        val file = cacheFile(key)
        if (!file.isFile || file.length() !in 1..MAX_ORIGINAL_BYTES.toLong()) return null
        return runCatching { file.readBytes().also { file.setLastModified(System.currentTimeMillis()) } }
            .getOrNull()
    }

    private fun writeDisk(key: String, bytes: ByteArray) {
        if (diskCacheBlocked()) return
        val destination = cacheFile(key)
        val temporary = File(cacheDirectory, destination.name + ".tmp")
        runCatching {
            temporary.outputStream().buffered().use { it.write(bytes) }
            if (diskCacheBlocked()) { temporary.delete(); return@runCatching }
            if (!temporary.renameTo(destination)) {
                destination.delete()
                if (!temporary.renameTo(destination)) throw IOException("Не удалось сохранить кэш миниатюры")
            }
            if (diskCacheBlocked()) { destination.delete(); return@runCatching }
            evictDiskCache()
            if (diskCacheBlocked()) destination.delete()
        }.onFailure { temporary.delete() }
    }

    private fun evictDiskCache() {
        val files = cacheDirectory.listFiles()?.filter { it.isFile && it.extension == "img" } ?: return
        var total = files.sumOf { it.length() }
        // Use hysteresis so a nearly-full cache isn't fully scanned and sorted after
        // every subsequent thumbnail write.
        if (total <= DISK_CACHE_EVICTION_TRIGGER_BYTES) return
        val targetSize = DISK_CACHE_BYTES * 7 / 8
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= targetSize) return
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private companion object {
        const val MEMORY_CACHE_BYTES = 24 * 1024 * 1024
        const val DISK_CACHE_BYTES = 128L * 1024 * 1024
        const val DISK_CACHE_EVICTION_TRIGGER_BYTES = DISK_CACHE_BYTES + DISK_CACHE_BYTES / 8
        const val MAX_THUMBNAIL_BYTES = 12 * 1024 * 1024
        const val MAX_ORIGINAL_BYTES = 40 * 1024 * 1024
    }
}
