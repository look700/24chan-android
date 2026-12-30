package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class OfflineArchiveEntry(
    val id: String,
    val boardId: String,
    val threadNumber: Int,
    val title: String,
    val archivedAt: Long,
    val postCount: Int,
    val mediaCount: Int,
    val totalBytes: Long,
    val missingFiles: Int = 0,
    val missingThread: Boolean = false,
    val folderId: String? = null
)

data class OfflineArchiveFolder(val id: String, val name: String, val createdAt: Long)

class OfflineArchiveStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = SecurePrefs.open(app, "offline-archives")
    private val root = File(app.filesDir, "offline-archives").apply { mkdirs() }
    private val mediaRoot = File(app.filesDir, "offline-archive-media").apply { mkdirs() }
    private val mutex = Mutex()
    private var activeDownloads = 0
    private val mutableEntries = MutableStateFlow(readEntries())
    val entries: StateFlow<List<OfflineArchiveEntry>> = mutableEntries
    private val mutableFolders = MutableStateFlow(readFolders())
    val folders: StateFlow<List<OfflineArchiveFolder>> = mutableFolders

    suspend fun createFolder(name: String): OfflineArchiveFolder = mutex.withLock {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(40)
        require(clean.isNotBlank()) { "Введите название папки" }
        require(mutableFolders.value.none { it.name.equals(clean, ignoreCase = true) }) { "Папка с таким названием уже существует" }
        val folder = OfflineArchiveFolder(java.util.UUID.randomUUID().toString(), clean, System.currentTimeMillis())
        mutableFolders.value = (mutableFolders.value + folder).sortedBy { it.name.lowercase() }
        persistFolders()
        folder
    }

    suspend fun renameFolder(id: String, name: String) = mutex.withLock {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(40)
        require(clean.isNotBlank()) { "Введите название папки" }
        require(mutableFolders.value.none { it.id != id && it.name.equals(clean, ignoreCase = true) }) { "Папка с таким названием уже существует" }
        mutableFolders.value = mutableFolders.value.map { if (it.id == id) it.copy(name = clean) else it }
        persistFolders()
    }

    suspend fun deleteFolder(id: String) = mutex.withLock {
        mutableFolders.value = mutableFolders.value.filterNot { it.id == id }
        mutableEntries.value = mutableEntries.value.map { if (it.folderId == id) it.copy(folderId = null) else it }
        persistFolders()
        persist()
    }

    suspend fun moveToFolder(entryIds: Set<String>, folderId: String?) = mutex.withLock {
        require(folderId == null || mutableFolders.value.any { it.id == folderId }) { "Папка не найдена" }
        mutableEntries.value = mutableEntries.value.map { if (it.id in entryIds) it.copy(folderId = folderId) else it }
        persist()
    }

    fun contains(boardId: String, threadNumber: Int): Boolean =
        mutableEntries.value.any { it.boardId == boardId && it.threadNumber == threadNumber }

    fun entry(boardId: String, threadNumber: Int): OfflineArchiveEntry? =
        mutableEntries.value.firstOrNull { it.boardId == boardId && it.threadNumber == threadNumber }

    suspend fun readThread(boardId: String, threadNumber: Int): ThreadSnapshot? = withContext(Dispatchers.IO) {
        val file = threadFile(boardId, threadNumber)
        if (!file.isFile || file.length() !in 1L..MAX_THREAD_BYTES) return@withContext null
        runCatching { decodeSnapshot(JSONObject(file.readText(Charsets.UTF_8))) }
            .getOrNull()?.takeIf { it.boardId == boardId && it.threadNumber == threadNumber && it.posts.isNotEmpty() }
    }

    suspend fun beginDownload() = mutex.withLock { activeDownloads++ }

    suspend fun finishDownload() = mutex.withLock {
        if (activeDownloads > 0) activeDownloads--
        if (activeDownloads == 0) withContext(Dispatchers.IO) { cleanupUnreferencedMedia() }
    }

    suspend fun saveMedia(boardId: String, path: String, bytes: ByteArray): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val url = MediaUrlResolver.resolve(boardId, path) ?: throw IOException("Недопустимый адрес вложения")
            if (bytes.isEmpty() || bytes.size > MAX_MEDIA_BYTES) throw IOException("Недопустимый размер вложения")
            val destination = mediaFile(url.toString(), path)
            if (destination.isFile && destination.length() in 1..MAX_MEDIA_BYTES.toLong()) return@withContext false
            atomicWrite(destination, bytes)
            true
        }
    }

    suspend fun saveMediaFile(boardId: String, path: String, source: File): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val url = MediaUrlResolver.resolve(boardId, path)
                ?: throw IOException("Недопустимый адрес вложения")
            if (!source.isFile || source.length() !in 1..MAX_MEDIA_BYTES.toLong()) {
                throw IOException("Недопустимый размер вложения")
            }
            val destination = mediaFile(url.toString(), path)
            if (destination.isFile && destination.length() in 1..MAX_MEDIA_BYTES.toLong()) return@withContext false
            val temporary = File(destination.parentFile, destination.name + ".tmp")
            try {
                source.inputStream().buffered().use { input ->
                    temporary.outputStream().buffered().use { output -> input.copyTo(output, 32 * 1024) }
                }
                if (!temporary.renameTo(destination)) {
                    destination.delete()
                    if (!temporary.renameTo(destination)) throw IOException("Не удалось сохранить офлайн-медиа")
                }
            } finally { temporary.delete() }
            true
        }
    }

    fun localMediaFile(boardId: String, path: String): File? {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return null
        return mediaFile(url.toString(), path).takeIf { it.isFile && it.length() in 1..MAX_MEDIA_BYTES.toLong() }
    }

    suspend fun hasMedia(boardId: String, path: String): Boolean = withContext(Dispatchers.IO) {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return@withContext false
        val file = mediaFile(url.toString(), path)
        file.isFile && file.length() in 1..MAX_MEDIA_BYTES.toLong()
    }

    suspend fun readMedia(boardId: String, path: String): ByteArray? = withContext(Dispatchers.IO) {
        val url = MediaUrlResolver.resolve(boardId, path) ?: return@withContext null
        val file = mediaFile(url.toString(), path)
        if (!file.isFile || file.length() !in 1..MAX_MEDIA_BYTES.toLong()) return@withContext null
        runCatching { file.readBytes() }.getOrNull()
    }

    suspend fun saveThread(snapshot: ThreadSnapshot, title: String, missingFiles: Int = 0) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (snapshot.posts.isEmpty()) throw IOException("Нельзя сохранить пустой тред")
            val id = key(snapshot.boardId, snapshot.threadNumber)
            val file = threadFile(snapshot.boardId, snapshot.threadNumber)
            val json = encodeSnapshot(snapshot).apply {
                put("archiveTitle", title)
                put("archiveMediaKeys", JSONArray().apply {
                    snapshot.posts.flatMap { it.files }.mapNotNull { media ->
                        MediaUrlResolver.resolve(snapshot.boardId, media.path)?.toString()
                    }.distinct().forEach(::put)
                })
            }
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_THREAD_BYTES) throw IOException("Тред слишком велик для офлайн-архива")
            atomicWrite(file, bytes)
            val totalBytes = file.length() + mediaKeys(file).sumOf { key -> mediaFile(key, "").takeIf { it.isFile }?.length() ?: 0L }
            val previous = mutableEntries.value.firstOrNull { it.id == id }
            val entry = OfflineArchiveEntry(
                id = id, boardId = snapshot.boardId, threadNumber = snapshot.threadNumber,
                title = title, archivedAt = System.currentTimeMillis(), postCount = snapshot.posts.size,
                mediaCount = mediaKeys(file).size, totalBytes = totalBytes,
                missingFiles = missingFiles, missingThread = false,
                folderId = previous?.folderId
            )
            mutableEntries.value = (listOf(entry) + mutableEntries.value.filterNot { it.id == id })
                .sortedByDescending { it.archivedAt }
            persist()
        }
    }

    suspend fun updateMissingCount(boardId: String, threadNumber: Int, missingFiles: Int) = mutex.withLock {
        val id = key(boardId, threadNumber)
        mutableEntries.value = mutableEntries.value.map {
            if (it.id == id) it.copy(missingFiles = missingFiles) else it
        }
        persist()
    }

    suspend fun remove(entry: OfflineArchiveEntry) = mutex.withLock {
        withContext(Dispatchers.IO) {
            threadFile(entry.boardId, entry.threadNumber).delete()
            mutableEntries.value = mutableEntries.value.filterNot { it.id == entry.id }
            persist()
            if (activeDownloads == 0) cleanupUnreferencedMedia()
        }
    }

    suspend fun removeAll() = mutex.withLock {
        withContext(Dispatchers.IO) {
            root.listFiles()?.filter { it.isFile && it.name.endsWith(".thread.json") }?.forEach { it.delete() }
            mutableEntries.value = emptyList()
            persist()
            if (activeDownloads == 0) cleanupUnreferencedMedia()
        }
    }

    suspend fun reconcile() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val threadFiles = root.listFiles()?.filter { it.isFile && it.name.endsWith(".thread.json") }.orEmpty()
            val recovered = mutableListOf<OfflineArchiveEntry>()
            val reconciled = mutableEntries.value.mapNotNull { entry ->
                val file = threadFile(entry.boardId, entry.threadNumber)
                if (!file.isFile || file.length() !in 1L..MAX_THREAD_BYTES) {
                    return@mapNotNull entry.copy(missingThread = true)
                }
                val snapshot = runCatching { decodeSnapshot(JSONObject(file.readText(Charsets.UTF_8))) }.getOrNull()
                    ?.takeIf { it.boardId == entry.boardId && it.threadNumber == entry.threadNumber && it.posts.isNotEmpty() }
                    ?: return@mapNotNull entry.copy(missingThread = true)
                val keys = readMediaKeys(file)
                val mediaFiles = snapshot.posts.flatMap { it.files }.filter { it.path.isNotBlank() }
                    .distinctBy { MediaUrlResolver.resolve(entry.boardId, it.path)?.toString() ?: it.path }
                val missing = mediaFiles.count { media ->
                    val url = MediaUrlResolver.resolve(entry.boardId, media.path)
                    url == null || (!mediaFile(url.toString(), media.path).isFile ||
                        mediaFile(url.toString(), media.path).length() !in 1..MAX_MEDIA_BYTES.toLong())
                }
                val bytes = file.length() + (keys ?: emptySet()).sumOf { key ->
                    mediaFile(key, "").takeIf { it.isFile }?.length() ?: 0L
                }
                entry.copy(
                    title = JSONObject(file.readText(Charsets.UTF_8)).optString("archiveTitle").ifBlank { entry.title },
                    postCount = snapshot.posts.size,
                    mediaCount = mediaFiles.size,
                    totalBytes = bytes,
                    missingFiles = missing,
                    missingThread = false
                )
            }.toMutableList()
            val knownIDs = reconciled.mapTo(mutableSetOf()) { it.id }
            for (file in threadFiles) {
                val json = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: continue
                val snapshot = runCatching { decodeSnapshot(json) }.getOrNull() ?: continue
                if (snapshot.boardId.isBlank() || snapshot.threadNumber <= 0 || snapshot.posts.isEmpty()) continue
                val id = key(snapshot.boardId, snapshot.threadNumber)
                if (!knownIDs.add(id)) continue
                val keys = readMediaKeys(file)
                val mediaFiles = snapshot.posts.flatMap { it.files }.filter { it.path.isNotBlank() }
                    .distinctBy { MediaUrlResolver.resolve(snapshot.boardId, it.path)?.toString() ?: it.path }
                val missing = mediaFiles.count { media ->
                    val url = MediaUrlResolver.resolve(snapshot.boardId, media.path)
                    url == null || (!mediaFile(url.toString(), media.path).isFile ||
                        mediaFile(url.toString(), media.path).length() !in 1..MAX_MEDIA_BYTES.toLong())
                }
                val title = json.optString("archiveTitle").ifBlank {
                    snapshot.posts.firstOrNull()?.subject?.takeIf { it.isNotBlank() } ?: "Тред №" + snapshot.threadNumber
                }
                val bytes = file.length() + (keys ?: emptySet()).sumOf { key ->
                    mediaFile(key, "").takeIf { it.isFile }?.length() ?: 0L
                }
                recovered += OfflineArchiveEntry(
                    id, snapshot.boardId, snapshot.threadNumber, title, file.lastModified(),
                    snapshot.posts.size, mediaFiles.size, bytes, missing
                )
            }
            val combined = (reconciled + recovered).distinctBy { it.id }.sortedByDescending { it.archivedAt }
            if (combined != mutableEntries.value) {
                mutableEntries.value = combined
                persist()
            }
            // Never delete an unindexed archive file: it may be the only remaining copy
            // after metadata loss. Valid manifests are used to recover entries above.
            if (activeDownloads == 0) cleanupUnreferencedMedia()
        }
    }

    suspend fun missingMediaCount(entry: OfflineArchiveEntry): Int? {
        val snapshot = readThread(entry.boardId, entry.threadNumber) ?: return null
        val uniquePaths = snapshot.posts.flatMap { it.files }.mapNotNull { file ->
            MediaUrlResolver.resolve(entry.boardId, file.path)?.toString()
        }.distinct()
        var missing = 0
        for (path in uniquePaths) if (!hasMedia(entry.boardId, path)) missing++
        return missing
    }

    private fun cleanupUnreferencedMedia() {
        val retained = mutableSetOf<String>()
        val archives = root.listFiles()?.filter { it.isFile && it.name.endsWith(".thread.json") }.orEmpty()

        for (file in archives) {
            val manifestKeys = readMediaKeys(file)
            if (manifestKeys != null) {
                retained.addAll(manifestKeys)
                continue
            }

            // Older archive versions did not persist archiveMediaKeys. Rebuild the
            // references from the snapshot before considering any media deletion.
            // If an archive cannot be decoded, abort cleanup rather than risk deleting
            // media that may still be its only offline copy.
            val snapshot = runCatching {
                decodeSnapshot(JSONObject(file.readText(Charsets.UTF_8)))
            }.getOrNull() ?: return
            snapshot.posts.asSequence()
                .flatMap { it.files.asSequence() }
                .mapNotNull { media -> MediaUrlResolver.resolve(snapshot.boardId, media.path)?.toString() }
                .forEach(retained::add)
        }

        val retainedDigests = retained.mapTo(mutableSetOf(), ::digest)
        mediaRoot.listFiles()?.filter { it.isFile && it.extension == "bin" }?.forEach { file ->
            if (file.nameWithoutExtension !in retainedDigests) file.delete()
        }
    }

    private fun mediaKeys(file: File): Set<String> = readMediaKeys(file) ?: emptySet()

    private fun readMediaKeys(file: File): Set<String>? {
        return try {
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("archiveMediaKeys") ?: return null
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeSnapshot(snapshot: ThreadSnapshot): JSONObject = JSONObject().apply {
        put("boardId", snapshot.boardId)
        put("threadNumber", snapshot.threadNumber)
        put("fetchedAtEpochMillis", snapshot.fetchedAtEpochMillis)
        put("posts", JSONArray().apply { snapshot.posts.forEach { post ->
            put(JSONObject().apply {
                put("number", post.number); put("subject", post.subject); put("name", post.name)
                put("date", post.date); put("timestamp", post.timestamp); put("plainText", post.plainText)
                put("html", post.html); put("isOriginalPost", post.isOriginalPost)
                put("references", JSONArray(post.references)); put("likes", post.likes ?: JSONObject.NULL)
                put("dislikes", post.dislikes ?: JSONObject.NULL); put("trip", post.trip ?: JSONObject.NULL)
                put("posterId", post.posterId ?: JSONObject.NULL); put("countryCode", post.countryCode ?: JSONObject.NULL)
                put("countryName", post.countryName ?: JSONObject.NULL); put("boardFlagCode", post.boardFlagCode ?: JSONObject.NULL)
                put("boardFlagName", post.boardFlagName ?: JSONObject.NULL); put("capcode", post.capcode ?: JSONObject.NULL)
                put("iconPath", post.iconPath ?: JSONObject.NULL); put("flagPath", post.flagPath ?: JSONObject.NULL)
                put("files", JSONArray().apply { post.files.forEach { file ->
                    put(JSONObject().apply {
                        put("path", file.path); put("thumbnail", file.thumbnail); put("name", file.name)
                        put("sizeKb", file.sizeKb); put("width", file.width); put("height", file.height)
                        put("duration", file.duration)
                    })
                } })
            })
        } })
    }

    private fun decodeSnapshot(json: JSONObject): ThreadSnapshot {
        val postsJson = json.optJSONArray("posts") ?: JSONArray()
        val posts = (0 until postsJson.length()).mapNotNull { index ->
            val item = postsJson.optJSONObject(index) ?: return@mapNotNull null
            val refs = item.optJSONArray("references") ?: JSONArray()
            val filesJson = item.optJSONArray("files") ?: JSONArray()
            val files = (0 until filesJson.length()).mapNotNull { fi ->
                val f = filesJson.optJSONObject(fi) ?: return@mapNotNull null
                MediaAttachment(f.optString("path"), f.optString("thumbnail"), f.optString("name"),
                    f.optInt("sizeKb"), f.optInt("width"), f.optInt("height"), f.optString("duration"))
            }
            ThreadPost(
                number = item.optInt("number"), subject = item.optString("subject"), name = item.optString("name"),
                date = item.optString("date"), timestamp = item.optLong("timestamp"),
                plainText = item.optString("plainText"), html = item.optString("html"),
                isOriginalPost = item.optBoolean("isOriginalPost"),
                references = (0 until refs.length()).mapNotNull { refs.optInt(it).takeIf { n -> n > 0 } },
                files = files, likes = item.nullableInt("likes"), dislikes = item.nullableInt("dislikes"),
                trip = item.nullableString("trip"), posterId = item.nullableString("posterId"),
                countryCode = item.nullableString("countryCode"), countryName = item.nullableString("countryName"),
                boardFlagCode = item.nullableString("boardFlagCode"), boardFlagName = item.nullableString("boardFlagName"),
                capcode = item.nullableString("capcode"), iconPath = item.nullableString("iconPath"),
                flagPath = item.nullableString("flagPath")
            )
        }
        return ThreadSnapshot(json.optString("boardId"), json.optInt("threadNumber"), posts,
            json.optLong("fetchedAtEpochMillis"))
    }

    private fun JSONObject.nullableString(key: String): String? =
        if (isNull(key) || !has(key)) null else optString(key).takeIf(String::isNotBlank)
    private fun JSONObject.nullableInt(key: String): Int? =
        if (isNull(key) || !has(key)) null else optInt(key)

    private fun readEntries(): List<OfflineArchiveEntry> {
        val raw = prefs.getString("entries.v1", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                OfflineArchiveEntry(o.getString("id"), o.getString("boardId"), o.getInt("threadNumber"),
                    o.optString("title"), o.optLong("archivedAt"), o.optInt("postCount"),
                    o.optInt("mediaCount"), o.optLong("totalBytes"), o.optInt("missingFiles"),
                    o.optBoolean("missingThread", false),
                    if (o.isNull("folderId")) null else o.optString("folderId").takeIf(String::isNotBlank))
            }.sortedByDescending { it.archivedAt }
        }.getOrDefault(emptyList())
    }

    private fun persistFolders() {
        val array = JSONArray()
        mutableFolders.value.forEach { folder -> array.put(JSONObject().apply {
            put("id", folder.id); put("name", folder.name); put("createdAt", folder.createdAt)
        }) }
        prefs.edit().putString("folders.v1", array.toString()).apply()
    }

    private fun readFolders(): List<OfflineArchiveFolder> {
        val raw = prefs.getString("folders.v1", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                OfflineArchiveFolder(item.getString("id"), item.getString("name"), item.optLong("createdAt"))
            }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    private fun persist() {
        val array = JSONArray()
        mutableEntries.value.forEach { e -> array.put(JSONObject().apply {
            put("id", e.id); put("boardId", e.boardId); put("threadNumber", e.threadNumber)
            put("title", e.title); put("archivedAt", e.archivedAt); put("postCount", e.postCount)
            put("mediaCount", e.mediaCount); put("totalBytes", e.totalBytes); put("missingFiles", e.missingFiles)
            put("missingThread", e.missingThread); put("folderId", e.folderId ?: JSONObject.NULL)
        }) }
        prefs.edit().putString("entries.v1", array.toString()).apply()
    }

    private fun threadFile(boardId: String, number: Int) = File(root, digest(key(boardId, number)) + ".thread.json")
    private fun mediaFile(url: String, path: String): File =
        File(mediaRoot, digest(url) + ".bin")
    private fun key(boardId: String, number: Int) = "$boardId/$number"
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun atomicWrite(destination: File, bytes: ByteArray) {
        val temporary = File(destination.parentFile, destination.name + ".tmp")
        try {
            temporary.outputStream().buffered().use { it.write(bytes) }
            if (!temporary.renameTo(destination)) {
                destination.delete()
                if (!temporary.renameTo(destination)) throw IOException("Не удалось атомарно сохранить офлайн-файл")
            }
        } finally { temporary.delete() }
    }

    companion object {
        @Volatile private var instance: OfflineArchiveStore? = null

        fun getInstance(context: Context): OfflineArchiveStore =
            instance ?: synchronized(this) {
                instance ?: OfflineArchiveStore(context).also { instance = it }
            }

        const val MAX_THREAD_BYTES = 16L * 1024 * 1024
        const val MAX_MEDIA_BYTES = 40 * 1024 * 1024
    }
}
