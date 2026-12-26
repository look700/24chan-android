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
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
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
    private val appSettings = context.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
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
    private val inFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ByteArray>>()
    private val memory = object : LruCache<String, ByteArray>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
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
        if (appSettings.getBoolean("paranoia", false)) return null
        val file = cacheFile("original|" + url.toString())
        return file.takeIf { it.isFile && it.length() in 1..MAX_ORIGINAL_BYTES.toLong() }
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
        if (appSettings.getBoolean("paranoia", false)) return false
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
            val savedFile = savedMediaStore.localFile(boardId, path)
            if (savedFile != null) {
                val savedBytes = withContext(Dispatchers.IO) {
                    runCatching { savedFile.readBytes() }.getOrNull()
                }
                if (savedBytes != null && savedBytes.isNotEmpty() && savedBytes.size <= maxBytes) {
                    memory.put(key, savedBytes)
                    return savedBytes
                }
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
    ): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", if (requireImage) "image/avif,image/webp,image/apng,image/*" else "*/*")
            .header("User-Agent", "24chan-android/0.1.0")
            .header("Referer", referer)
            .get()
            .build()

        client.newCall(request).execute().use { response ->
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
        if (appSettings.getBoolean("paranoia", false)) return null
        val file = cacheFile(key)
        if (!file.isFile || file.length() !in 1..MAX_ORIGINAL_BYTES.toLong()) return null
        return runCatching { file.readBytes().also { file.setLastModified(System.currentTimeMillis()) } }
            .getOrNull()
    }

    private fun writeDisk(key: String, bytes: ByteArray) {
        if (appSettings.getBoolean("paranoia", false)) return
        val destination = cacheFile(key)
        val temporary = File(cacheDirectory, destination.name + ".tmp")
        runCatching {
            temporary.outputStream().buffered().use { it.write(bytes) }
            if (appSettings.getBoolean("paranoia", false)) { temporary.delete(); return@runCatching }
            if (!temporary.renameTo(destination)) {
                destination.delete()
                if (!temporary.renameTo(destination)) throw IOException("Не удалось сохранить кэш миниатюры")
            }
            if (appSettings.getBoolean("paranoia", false)) { destination.delete(); return@runCatching }
            evictDiskCache()
            if (appSettings.getBoolean("paranoia", false)) destination.delete()
        }.onFailure { temporary.delete() }
    }

    private fun evictDiskCache() {
        val files = cacheDirectory.listFiles()?.filter { it.isFile && it.extension == "img" } ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_CACHE_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= DISK_CACHE_BYTES) return
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private companion object {
        const val MEMORY_CACHE_BYTES = 24 * 1024 * 1024
        const val DISK_CACHE_BYTES = 128L * 1024 * 1024
        const val MAX_THUMBNAIL_BYTES = 12 * 1024 * 1024
        const val MAX_ORIGINAL_BYTES = 40 * 1024 * 1024
    }
}
