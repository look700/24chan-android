package app.chan24.android.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class ComposeSavedAttachment(
    val id: String,
    val name: String,
    val mime: String,
    val fileName: String,
    val byteCount: Int
)

data class ComposeSavedDraft(
    val id: String,
    val board: String,
    val thread: Int,
    val name: String,
    val text: String,
    val subject: String,
    val sage: Boolean,
    val opMark: Boolean,
    val updatedAt: Long,
    val attachments: List<ComposeSavedAttachment>
) {
    val totalAttachmentBytes: Long
        get() = attachments.sumOf { it.byteCount.coerceAtLeast(0).toLong() }

    val preview: String
        get() = text.trim().takeIf(String::isNotEmpty)?.take(100)
            ?: subject.takeIf(String::isNotBlank)
            ?: if (attachments.isEmpty()) "Пустой черновик" else "Вложения: " + attachments.size
}

data class ComposeDraftContent(
    val text: String,
    val subject: String,
    val sage: Boolean,
    val opMark: Boolean
)

data class ComposeDraftLoad(
    val attachments: List<PostingAttachment>,
    val missing: Int
)

class ComposeDraftStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "24chanDrafts")
    private val indexFile = File(root, "index.json")
    private val atomicIndex = AtomicFile(indexFile)
    private val lock = Any()
    private val mutableRevision = MutableStateFlow(0)
    val revision = mutableRevision.asStateFlow()

    suspend fun records(board: String, thread: Int): List<ComposeSavedDraft> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: return@synchronized emptyList()
            cleanupOrphanedFolders(records)
            records.filter { it.board == board && it.thread == thread }.sortedByDescending { it.updatedAt }
        }
    }

    suspend fun count(): Int = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: return@synchronized 0
            cleanupOrphanedFolders(records)
            records.size
        }
    }

    suspend fun totalAttachmentBytes(): Long = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: return@synchronized 0L
            cleanupOrphanedFolders(records)
            records.sumOf { it.totalAttachmentBytes }
        }
    }

    suspend fun create(board: String, thread: Int, name: String): ComposeSavedDraft =
        save(board, thread, null, name, ComposeDraftContent("", "", false, false), emptyList())

    suspend fun save(
        board: String,
        thread: Int,
        id: String?,
        name: String,
        content: ComposeDraftContent,
        attachments: List<PostingAttachment>
    ): ComposeSavedDraft = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: throw IOException("Индекс черновиков повреждён; данные не изменены.")
            cleanupOrphanedFolders(records)
            val identifier = id ?: UUID.randomUUID().toString()
            val existing = records.firstOrNull { it.id == identifier }
            if (existing != null && (existing.board != board || existing.thread != thread)) {
                throw IOException("Не удалось проверить данные черновика.")
            }
            if (existing == null && records.size >= MAX_DRAFTS) {
                throw IOException("Сохранено слишком много черновиков. Удалите ненужные и попробуйте снова.")
            }
            val newBytes = attachments.sumOf { it.bytes.size.toLong() }
            if (attachments.any { it.bytes.isEmpty() } ||
                attachments.size > PostingValidation.MAX_FILES || newBytes > PostingValidation.MAX_TOTAL_BYTES
            ) {
                throw IOException("Вложения черновика превышают лимит 4 файлов или 40 МБ.")
            }
            val otherBytes = records.filterNot { it.id == identifier }.sumOf { it.totalAttachmentBytes }
            if (newBytes > MAX_STORED_BYTES || otherBytes > MAX_STORED_BYTES - newBytes) {
                throw IOException("Черновики заняли лимит хранилища (200 МБ). Удалите старые черновики или вложения.")
            }

            val folder = folderFor(identifier)
            if (!folder.exists() && !folder.mkdirs()) throw IOException("Не удалось создать каталог черновика.")
            val oldById = existing?.attachments?.associateBy { it.id }.orEmpty()
            val descriptors = mutableListOf<ComposeSavedAttachment>()
            val newlyWritten = mutableListOf<File>()
            try {
                for (attachment in attachments) {
                    val old = oldById[attachment.id]
                    val oldFile = old?.fileName?.takeIf(::isSafeFileName)?.let { folder.resolve(it) }
                    val canReuse = old != null && old.byteCount == attachment.bytes.size &&
                        oldFile != null && oldFile.isFile && oldFile.length() == attachment.bytes.size.toLong()
                    val fileName = if (canReuse) {
                        old!!.fileName
                    } else {
                        val token = attachment.id.filter { it.isLetterOrDigit() || it == '-' }.take(48)
                            .ifBlank { UUID.randomUUID().toString() }
                        val nextName = token + "-" + UUID.randomUUID().toString() + ".bin"
                        val target = File(folder, nextName)
                        writeAtomic(target, attachment.bytes)
                        newlyWritten += target
                        nextName
                    }
                    descriptors += ComposeSavedAttachment(
                        id = attachment.id,
                        name = attachment.name,
                        mime = attachment.mime,
                        fileName = fileName,
                        byteCount = attachment.bytes.size
                    )
                }
                val cleanName = name.trim().take(40).ifBlank { "Черновик" }
                val record = ComposeSavedDraft(
                    id = identifier,
                    board = board,
                    thread = thread,
                    name = cleanName,
                    text = content.text,
                    subject = content.subject,
                    sage = content.sage,
                    opMark = content.opMark,
                    updatedAt = System.currentTimeMillis(),
                    attachments = descriptors
                )
                val updated = records.filterNot { it.id == identifier } + record
                writeRecords(updated.sortedByDescending { it.updatedAt })
                cleanupDraftFiles(folder, descriptors)
                record
            } catch (error: Exception) {
                newlyWritten.forEach { it.delete() }
                if (existing == null) folder.deleteRecursively()
                throw if (error is IOException) error else IOException(
                    "Не удалось сохранить вложение черновика: " + (error.localizedMessage ?: "ошибка записи")
                )
            }
        }
    }

    suspend fun loadAttachments(record: ComposeSavedDraft): ComposeDraftLoad = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (record.attachments.size > PostingValidation.MAX_FILES ||
                record.totalAttachmentBytes > PostingValidation.MAX_TOTAL_BYTES
            ) return@synchronized ComposeDraftLoad(emptyList(), record.attachments.size)
            val folder = runCatching { folderFor(record.id) }.getOrNull()
                ?: return@synchronized ComposeDraftLoad(emptyList(), record.attachments.size)
            val loaded = mutableListOf<PostingAttachment>()
            var missing = 0
            record.attachments.forEach { item ->
                if (!isSafeFileName(item.fileName) || item.byteCount <= 0) {
                    missing++
                } else {
                    val file = File(folder, item.fileName)
                    val bytes = runCatching {
                        AtomicFile(file).openRead().use { input ->
                            input.readBytes().takeIf { it.size == item.byteCount }
                        }
                    }.getOrNull()
                    if (bytes == null) missing++ else {
                        loaded += PostingAttachment(item.name, item.mime, bytes, item.id)
                    }
                }
            }
            ComposeDraftLoad(loaded, missing)
        }
    }

    suspend fun rename(id: String, name: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: throw IOException("Индекс черновиков повреждён.")
            val index = records.indexOfFirst { it.id == id }
            if (index < 0) return@synchronized
            val cleanName = name.trim().take(40).ifBlank { "Черновик" }
            val updated = records.toMutableList()
            updated[index] = updated[index].copy(name = cleanName, updatedAt = System.currentTimeMillis())
            writeRecords(updated.sortedByDescending { it.updatedAt })
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val records = readRecords() ?: throw IOException("Индекс черновиков повреждён.")
            if (records.none { it.id == id }) return@synchronized
            writeRecords(records.filterNot { it.id == id })
            runCatching { folderFor(id).deleteRecursively() }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (root.exists() && !root.deleteRecursively()) throw IOException("Не удалось очистить хранилище черновиков.")
            mutableRevision.value++
        }
    }

    private fun readRecords(): List<ComposeSavedDraft>? {
        if (!indexFile.exists() && !File(indexFile.path + ".bak").exists()) return emptyList()
        return runCatching {
            val array = JSONArray(atomicIndex.openRead().use { String(it.readBytes(), Charsets.UTF_8) })
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: throw IOException("Повреждён индекс черновиков.")
                    val id = item.optString("id")
                    val board = item.optString("board")
                    val thread = item.optInt("thread", -1)
                    if (!isSafeId(id) || board.isBlank() || thread < 0) throw IOException("Повреждён индекс черновиков.")
                    val attachmentsJson = item.optJSONArray("attachments")
                        ?: throw IOException("Повреждён индекс вложений черновика.")
                    val attachments = buildList {
                        for (j in 0 until attachmentsJson.length()) {
                            val file = attachmentsJson.optJSONObject(j)
                                ?: throw IOException("Повреждён индекс вложений черновика.")
                            val fileName = file.optString("fileName")
                            val byteCount = file.optInt("byteCount", -1)
                            val attachmentId = file.optString("id")
                            if (!isSafeFileName(fileName) || byteCount <= 0 || attachmentId.isBlank()) {
                                throw IOException("Повреждён индекс вложений черновика.")
                            }
                            add(ComposeSavedAttachment(
                                id = attachmentId,
                                name = file.optString("name"),
                                mime = file.optString("mime"),
                                fileName = fileName,
                                byteCount = byteCount
                            ))
                        }
                    }
                    add(ComposeSavedDraft(
                        id = id,
                        board = board,
                        thread = thread,
                        name = item.optString("name", "Черновик").take(40),
                        text = item.optString("text"),
                        subject = item.optString("subject"),
                        sage = item.optBoolean("sage", false),
                        opMark = item.optBoolean("opMark", false),
                        updatedAt = item.optLong("updatedAt", 0L),
                        attachments = attachments
                    ))
                }
            }
        }.getOrNull()
    }

    private fun writeRecords(records: List<ComposeSavedDraft>) {
        if (!root.exists() && !root.mkdirs()) throw IOException("Не удалось создать хранилище черновиков.")
        val array = JSONArray().apply {
            records.forEach { record ->
                put(JSONObject().apply {
                    put("id", record.id)
                    put("board", record.board)
                    put("thread", record.thread)
                    put("name", record.name)
                    put("text", record.text)
                    put("subject", record.subject)
                    put("sage", record.sage)
                    put("opMark", record.opMark)
                    put("updatedAt", record.updatedAt)
                    put("attachments", JSONArray().apply {
                        record.attachments.forEach { attachment ->
                            put(JSONObject().apply {
                                put("id", attachment.id)
                                put("name", attachment.name)
                                put("mime", attachment.mime)
                                put("fileName", attachment.fileName)
                                put("byteCount", attachment.byteCount)
                            })
                        }
                    })
                })
            }
        }
        var stream: FileOutputStream? = null
        try {
            val output = atomicIndex.startWrite()
            stream = output
            output.write(array.toString().toByteArray(Charsets.UTF_8))
            atomicIndex.finishWrite(output)
            mutableRevision.value++
        } catch (error: Exception) {
            stream?.let { atomicIndex.failWrite(it) }
            throw IOException("Не удалось сохранить индекс черновиков.", error)
        }
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val atomic = AtomicFile(target)
        var stream: FileOutputStream? = null
        try {
            val output = atomic.startWrite()
            stream = output
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (error: Exception) {
            stream?.let { atomic.failWrite(it) }
            throw error
        }
    }

    private fun cleanupDraftFiles(folder: File, descriptors: List<ComposeSavedAttachment>) {
        val retained = descriptors.mapTo(mutableSetOf()) { it.fileName }
        folder.listFiles()?.forEach { file ->
            if (file.isFile && file.extension == "bin" && file.name !in retained && isSafeFileName(file.name)) {
                file.delete()
            }
        }
    }

    private fun cleanupOrphanedFolders(records: List<ComposeSavedDraft>) {
        if ((!indexFile.exists() && !File(indexFile.path + ".bak").exists()) || readRecords() == null) return
        val retained = records.mapTo(mutableSetOf()) { it.id }
        root.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
            if (folder.name !in retained && isSafeId(folder.name)) folder.deleteRecursively()
        }
    }

    private fun folderFor(id: String): File {
        if (!isSafeId(id)) throw IOException("Некорректный идентификатор черновика.")
        return File(root, id)
    }

    private fun isSafeId(id: String): Boolean = id.length in 1..64 && id.all { it.isLetterOrDigit() || it == '-' }
    private fun isSafeFileName(name: String): Boolean =
        name.length in 5..128 && name == File(name).name && name.endsWith(".bin") &&
            name.all { it.isLetterOrDigit() || it == '-' || it == '.' }

    companion object {
        private const val MAX_DRAFTS = 50
        private const val MAX_STORED_BYTES = 200L * 1024 * 1024
        @Volatile private var instance: ComposeDraftStore? = null
        fun getInstance(context: Context): ComposeDraftStore =
            instance ?: synchronized(this) {
                instance ?: ComposeDraftStore(context).also { instance = it }
            }
    }
}
