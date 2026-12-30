package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class SavedMediaEntry(
    val id: String,
    val boardId: String,
    val threadNumber: Int,
    val threadTitle: String,
    val postNumber: Int,
    val path: String,
    val name: String,
    val sizeKb: Int,
    val width: Int,
    val height: Int,
    val kind: MediaKind,
    val savedAt: Long,
    val localPath: String,
    val folderId: String? = null
)

data class SavedMediaFolder(val id: String, val name: String, val createdAt: Long)

class SavedMediaStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = SecurePrefs.open(appContext, "saved-media")
    private val directory = File(appContext.filesDir, "saved-media").apply { mkdirs() }
    private val mutex = Mutex()
    private val mutableEntries = MutableStateFlow(readEntries())
    val entries: StateFlow<List<SavedMediaEntry>> = mutableEntries
    private val mutableFolders = MutableStateFlow(readFolders())
    val folders: StateFlow<List<SavedMediaFolder>> = mutableFolders

    suspend fun createFolder(name: String): SavedMediaFolder = mutex.withLock {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(40)
        require(clean.isNotBlank()) { "Введите название папки" }
        require(mutableFolders.value.none { it.name.equals(clean, ignoreCase = true) }) { "Папка с таким названием уже существует" }
        val folder = SavedMediaFolder(java.util.UUID.randomUUID().toString(), clean, System.currentTimeMillis())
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

    suspend fun renameEntry(entryId: String, name: String) = mutex.withLock {
        val clean = name.trim().replace(Regex("[/\\\\\\u0000-\\u001f]"), "_").take(120)
        require(clean.isNotBlank()) { "Введите имя файла" }
        mutableEntries.value = mutableEntries.value.map { if (it.id == entryId) it.copy(name = clean) else it }
        persist()
    }

    suspend fun save(
        boardId: String,
        threadNumber: Int,
        threadTitle: String,
        postNumber: Int,
        file: MediaAttachment,
        repository: MediaRepository
    ): Boolean = mutex.withLock {
        val url = MediaUrlResolver.resolve(boardId, file.path)
            ?: throw IOException("Недопустимый адрес вложения")
        val id = url.toString()
        val alreadySaved = withContext(Dispatchers.IO) {
            mutableEntries.value.any { it.id == id && resolveLocalFile(it) != null }
        }
        if (alreadySaved) return@withLock false

        val bytes = repository.loadOriginal(boardId, file.path)
        if (bytes.isEmpty() || bytes.size > MAX_SAVED_MEDIA_BYTES) throw IOException("Недопустимый размер файла")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val extension = file.name.substringAfterLast('.', file.extension)
            .lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
        val destination = File(directory, "$digest.$extension")
        val temporary = File(directory, "$digest.$extension.tmp")
        try {
            withContext(Dispatchers.IO) {
                temporary.outputStream().buffered().use { it.write(bytes) }
                if (!temporary.renameTo(destination)) throw IOException("Не удалось записать файл медиатеки")
            }
        } finally {
            temporary.delete()
        }

        val entry = SavedMediaEntry(
            id = id,
            boardId = boardId,
            threadNumber = threadNumber,
            threadTitle = threadTitle,
            postNumber = postNumber,
            path = file.path,
            name = file.name,
            sizeKb = maxOf(file.sizeKb, (bytes.size + 1023) / 1024),
            width = file.width,
            height = file.height,
            kind = file.kind,
            savedAt = System.currentTimeMillis(),
            localPath = destination.absolutePath
        )
        mutableEntries.value = (listOf(entry) + mutableEntries.value.filterNot { it.id == id })
            .sortedByDescending { it.savedAt }
        withContext(Dispatchers.IO) { persist() }
        true
    }

    suspend fun saveFromFile(
        boardId: String, threadNumber: Int, threadTitle: String, postNumber: Int,
        file: MediaAttachment, source: File
    ): Boolean = mutex.withLock {
        val url = MediaUrlResolver.resolve(boardId, file.path) ?: throw IOException("Недопустимый адрес вложения")
        if (!source.isFile || source.length() !in 1..MAX_SAVED_MEDIA_BYTES.toLong()) throw IOException("Недопустимый размер файла")
        val id = url.toString()
        val alreadySaved = withContext(Dispatchers.IO) { mutableEntries.value.any { it.id == id && resolveLocalFile(it) != null } }
        if (alreadySaved) return@withLock false
        val digest = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val extension = file.name.substringAfterLast('.', file.extension).lowercase()
            .filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
        val destination = File(directory, "$digest.$extension")
        val temporary = File(directory, "$digest.$extension.tmp")
        try {
            withContext(Dispatchers.IO) {
                source.inputStream().buffered().use { input ->
                    temporary.outputStream().buffered().use { output -> input.copyTo(output, 32 * 1024) }
                }
                if (!temporary.renameTo(destination)) {
                    destination.delete()
                    if (!temporary.renameTo(destination)) throw IOException("Не удалось записать файл медиатеки")
                }
            }
        } finally { temporary.delete() }
        val entry = SavedMediaEntry(
            id = id, boardId = boardId, threadNumber = threadNumber, threadTitle = threadTitle,
            postNumber = postNumber, path = file.path, name = file.name,
            sizeKb = maxOf(file.sizeKb, ((source.length() + 1023) / 1024).toInt()),
            width = file.width, height = file.height, kind = file.kind,
            savedAt = System.currentTimeMillis(), localPath = destination.absolutePath
        )
        mutableEntries.value = (listOf(entry) + mutableEntries.value.filterNot { it.id == id }).sortedByDescending { it.savedAt }
        withContext(Dispatchers.IO) { persist() }
        true
    }

    suspend fun remove(entry: SavedMediaEntry) = mutex.withLock {
        withContext(Dispatchers.IO) { resolveLocalFile(entry)?.delete() }
        mutableEntries.value = mutableEntries.value.filterNot { it.id == entry.id }
        withContext(Dispatchers.IO) { persist() }
    }

    suspend fun reconcile() = mutex.withLock {
        val valid = withContext(Dispatchers.IO) {
            mutableEntries.value.filter { resolveLocalFile(it) != null }
        }
        if (valid.size != mutableEntries.value.size) {
            mutableEntries.value = valid
            withContext(Dispatchers.IO) { persist() }
        }
    }

    fun localFile(boardId: String, path: String): File? {
        val url = MediaUrlResolver.resolve(boardId, path)?.toString() ?: return null
        val entry = mutableEntries.value.firstOrNull { it.id == url } ?: return null
        return resolveLocalFile(entry)
    }

    private fun resolveLocalFile(entry: SavedMediaEntry): File? {
        val file = runCatching { File(entry.localPath).canonicalFile }.getOrNull() ?: return null
        val root = runCatching { directory.canonicalFile }.getOrNull() ?: return null
        return file.takeIf { it.parentFile == root && it.isFile && it.length() in 1..MAX_SAVED_MEDIA_BYTES.toLong() }
    }

    private fun persist() {
        val array = JSONArray()
        mutableEntries.value.forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.id)
                put("boardId", entry.boardId)
                put("threadNumber", entry.threadNumber)
                put("threadTitle", entry.threadTitle)
                put("postNumber", entry.postNumber)
                put("path", entry.path)
                put("name", entry.name)
                put("sizeKb", entry.sizeKb)
                put("width", entry.width)
                put("height", entry.height)
                put("kind", entry.kind.name)
                put("savedAt", entry.savedAt)
                put("localPath", entry.localPath)
                put("folderId", entry.folderId ?: JSONObject.NULL)
            })
        }
        prefs.edit().putString("entries.v1", array.toString()).apply()
    }

    private fun persistFolders() {
        val array = JSONArray()
        mutableFolders.value.forEach { folder -> array.put(JSONObject().apply {
            put("id", folder.id); put("name", folder.name); put("createdAt", folder.createdAt)
        }) }
        prefs.edit().putString("folders.v1", array.toString()).apply()
    }

    private fun readFolders(): List<SavedMediaFolder> {
        val raw = prefs.getString("folders.v1", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                SavedMediaFolder(item.getString("id"), item.getString("name"), item.optLong("createdAt"))
            }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    private fun readEntries(): List<SavedMediaEntry> {
        val raw = prefs.getString("entries.v1", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val kind = runCatching { MediaKind.valueOf(item.optString("kind")) }.getOrNull()
                    ?: return@mapNotNull null
                SavedMediaEntry(
                    id = item.getString("id"),
                    boardId = item.getString("boardId"),
                    threadNumber = item.getInt("threadNumber"),
                    threadTitle = item.optString("threadTitle"),
                    postNumber = item.getInt("postNumber"),
                    path = item.getString("path"),
                    name = item.getString("name"),
                    sizeKb = item.optInt("sizeKb"),
                    width = item.optInt("width"),
                    height = item.optInt("height"),
                    kind = kind,
                    savedAt = item.optLong("savedAt"),
                    localPath = item.getString("localPath"),
                    folderId = if (item.isNull("folderId")) null else item.optString("folderId").takeIf(String::isNotBlank)
                )
            }.sortedByDescending { it.savedAt }
        }.getOrDefault(emptyList())
    }

    companion object {
        @Volatile private var instance: SavedMediaStore? = null

        fun getInstance(context: Context): SavedMediaStore =
            instance ?: synchronized(this) {
                instance ?: SavedMediaStore(context).also { instance = it }
            }

        const val MAX_SAVED_MEDIA_BYTES = 40 * 1024 * 1024
    }
}
