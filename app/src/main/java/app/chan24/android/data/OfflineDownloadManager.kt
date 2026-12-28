package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.ThreadRepository
import app.chan24.android.domain.ThreadSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class ArchiveEstimate(val postCount: Int, val mediaCount: Int, val estimatedBytes: Long)
data class ArchiveConfirmation(
    val boardId: String, val threadNumber: Int, val title: String,
    val estimate: ArchiveEstimate, val isUpdate: Boolean
)
data class ArchiveDownloadJob(
    val boardId: String, val threadNumber: Int, val title: String, val startedAt: Long,
    val completedFiles: Int = 0, val totalFiles: Int = 0,
    val bytesDownloaded: Long = 0, val expectedBytes: Long = 0,
    val currentFileName: String? = null, val isPaused: Boolean = false,
    val isCancelling: Boolean = false, val error: String? = null
) {
    val id: String get() = "${boardId}/${threadNumber}"
    val fraction: Float get() = if (totalFiles <= 0) 0f else
        (completedFiles.toFloat() / totalFiles).coerceIn(0f, 1f)
}

class OfflineDownloadManager(
    context: Context,
    private val threadRepository: ThreadRepository,
    private val mediaRepository: MediaRepository,
    private val archiveStore: OfflineArchiveStore
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("offline-download-recovery", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableJobs = MutableStateFlow(restoreJobs())
    val jobs: StateFlow<List<ArchiveDownloadJob>> = mutableJobs
    private val mutableConfirmation = MutableStateFlow<ArchiveConfirmation?>(null)
    val confirmation: StateFlow<ArchiveConfirmation?> = mutableConfirmation
    private val mutablePreparing = MutableStateFlow<Set<String>>(emptySet())
    val preparing: StateFlow<Set<String>> = mutablePreparing
    private val mutableError = MutableStateFlow<String?>(null)
    val preparationError: StateFlow<String?> = mutableError
    private val running = ConcurrentHashMap<String, Job>()
    private val pauseSignals = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()
    private val downloadSemaphore = Semaphore(permits = 2)
    private val preparedSnapshots = ConcurrentHashMap<String, ThreadSnapshot>()

    fun request(boardId: String, threadNumber: Int, title: String) {
        val id = "${boardId}/${threadNumber}"
        if (id in mutablePreparing.value || running[id]?.isActive == true) return
        mutablePreparing.value = mutablePreparing.value + id
        mutableError.value = null
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    try {
                        threadRepository.loadThread(boardId, threadNumber, forceFullRefresh = archiveStore.contains(boardId, threadNumber))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        threadRepository.cachedThread(boardId, threadNumber)
                            ?: archiveStore.readThread(boardId, threadNumber)
                            ?: throw error
                    }
                }
                val (uniqueFiles, estimate) = withContext(Dispatchers.IO) {
                    val uniqueFiles = snapshot.posts.asSequence()
                        .flatMap { it.files.asSequence() }
                        .filter { it.path.isNotBlank() }
                        .distinctBy { MediaUrlResolver.resolve(boardId, it.path)?.toString() ?: it.path }
                        .toList()
                    val missingFiles = uniqueFiles.filterNot { archiveStore.hasMedia(boardId, it.path) }
                    val estimate = missingFiles.sumOf { it.sizeKb.coerceAtLeast(0).toLong() * 1024L } +
                        snapshot.posts.size.toLong() * 900L
                    uniqueFiles to estimate
                }
                val nextConfirmation = ArchiveConfirmation(
                    boardId, threadNumber,
                    title.ifBlank { snapshot.posts.firstOrNull()?.subject ?: "Тред №${threadNumber}" },
                    ArchiveEstimate(snapshot.posts.size, uniqueFiles.size, estimate),
                    archiveStore.contains(boardId, threadNumber)
                )
                // The dialog exposes only one pending confirmation. Release the previous
                // snapshot before replacing it so a large thread cannot remain retained.
                mutableConfirmation.value?.let { previous ->
                    preparedSnapshots.remove("${previous.boardId}/${previous.threadNumber}")
                }
                preparedSnapshots[id] = snapshot
                mutableConfirmation.value = nextConfirmation
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableError.value = error.message ?: "Не удалось подготовить офлайн-архив"
            } finally {
                mutablePreparing.value = mutablePreparing.value - id
            }
        }
    }

    fun dismissConfirmation() {
        mutableConfirmation.value?.let { preparedSnapshots.remove(it.boardId + "/" + it.threadNumber) }
        mutableConfirmation.value = null
    }
    fun dismissError() { mutableError.value = null }
    fun isArchived(boardId: String, threadNumber: Int): Boolean = archiveStore.contains(boardId, threadNumber)
    fun isPreparing(boardId: String, threadNumber: Int): Boolean = "$boardId/$threadNumber" in mutablePreparing.value

    fun confirm() {
        val confirmation = mutableConfirmation.value ?: return
        mutableConfirmation.value = null
        val id = confirmation.boardId + "/" + confirmation.threadNumber
        start(confirmation.boardId, confirmation.threadNumber, confirmation.title, preparedSnapshots.remove(id))
    }

    fun start(boardId: String, threadNumber: Int, title: String, prepared: ThreadSnapshot? = null) {
        val id = "${boardId}/${threadNumber}"
        if (running[id]?.isActive == true) return
        mutableJobs.update { current ->
            current.filterNot { it.id == id } + ArchiveDownloadJob(boardId, threadNumber, title, System.currentTimeMillis())
        }
        persistJobs()
        val pause = MutableStateFlow(false)
        pauseSignals[id] = pause
        val task = scope.launch(context = Dispatchers.IO, start = CoroutineStart.LAZY) {
            var archiveSessionStarted = false
            try {
                archiveStore.beginDownload()
                archiveSessionStarted = true
                val snapshot = prepared ?: try {
                    downloadSemaphore.withPermit {
                        threadRepository.loadThread(
                            boardId, threadNumber,
                            forceFullRefresh = archiveStore.contains(boardId, threadNumber)
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    threadRepository.cachedThread(boardId, threadNumber)
                        ?: archiveStore.readThread(boardId, threadNumber)
                        ?: throw error
                }
                val files = snapshot.posts.flatMap { post -> post.files.map { post.number to it } }
                    .filter { it.second.path.isNotBlank() }
                    .distinctBy { MediaUrlResolver.resolve(boardId, it.second.path)?.toString() ?: it.second.path }
                val missingFiles = files.filterNot { archiveStore.hasMedia(boardId, it.second.path) }
                val expected = missingFiles.sumOf { it.second.sizeKb.coerceAtLeast(0).toLong() * 1024L }
                updateJob(id) { it.copy(totalFiles = files.size, expectedBytes = expected) }
                var completed = 0
                var bytes = 0L
                var missing = 0
                for ((_, file) in files) {
                    pause.first { !it }
                    currentCoroutineContext().ensureActive()
                    if (archiveStore.hasMedia(boardId, file.path)) {
                        completed++
                        updateJob(id) { it.copy(completedFiles = completed, currentFileName = null) }
                        continue
                    }
                    if (file.sizeKb > 0) {
                        val required = (file.sizeKb.toLong() * 1024L * 1.15).toLong() + 16L * 1024L * 1024L
                        if (appContext.filesDir.usableSpace < required) {
                            missing++
                            completed++
                            updateJob(id) { it.copy(completedFiles = completed, currentFileName = null) }
                            continue
                        }
                    }
                    var downloaded: ByteArray? = null
                    for (attempt in 0..2) {
                        try {
                            updateJob(id) { it.copy(currentFileName = file.name) }
                            val data = downloadSemaphore.withPermit { mediaRepository.loadOriginal(boardId, file.path) }
                            archiveStore.saveMedia(boardId, file.path, data)
                            downloaded = data
                            break
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (attempt < 2) delay(500L * (attempt + 1))
                        }
                    }
                    if (downloaded == null) {
                        missing++
                        completed++
                        updateJob(id) { it.copy(completedFiles = completed, currentFileName = null) }
                    } else {
                        completed++
                        bytes += downloaded.size.toLong()
                        updateJob(id) { it.copy(completedFiles = completed, bytesDownloaded = bytes, currentFileName = null) }
                    }
                }
                pause.first { !it }
                archiveStore.saveThread(snapshot, title, missing)
                if (missing > 0) updateJob(id) {
                    it.copy(error = "Тред сохранён, но не удалось скачать вложений: $missing. Нажмите «Повторить».")
                } else removeJob(id)
            } catch (cancelled: CancellationException) {
                removeJob(id)
                throw cancelled
            } catch (error: Exception) {
                updateJob(id) { it.copy(error = error.message ?: "Ошибка офлайн-загрузки", isPaused = false, currentFileName = null) }
            } finally {
                if (archiveSessionStarted) withContext(NonCancellable) { archiveStore.finishDownload() }
                pauseSignals.remove(id)
                running.remove(id)
                persistJobs()
            }
        }
        running[id] = task
        task.start()
    }

    fun pause(id: String) {
        pauseSignals[id]?.value = true
        updateJob(id) { it.copy(isPaused = true) }
    }
    fun resume(id: String) {
        pauseSignals[id]?.value = false
        updateJob(id) { it.copy(isPaused = false) }
    }
    fun cancel(id: String) {
        updateJob(id) { it.copy(isCancelling = true) }
        running[id]?.cancel()
        if (running[id] == null) removeJob(id)
    }
    fun retry(id: String) {
        val job = mutableJobs.value.firstOrNull { it.id == id } ?: return
        if (job.error != null) start(job.boardId, job.threadNumber, job.title)
    }
    suspend fun removeArchive(entry: OfflineArchiveEntry) {
        cancel(entry.id)
        running[entry.id]?.cancelAndJoin()
        archiveStore.remove(entry)
    }
    suspend fun clearAll() {
        running.values.toList().forEach { it.cancel() }
        running.values.toList().forEach { it.join() }
        mutableJobs.update { emptyList() }
        persistJobs()
        archiveStore.removeAll()
    }

    private fun updateJob(id: String, transform: (ArchiveDownloadJob) -> ArchiveDownloadJob) {
        mutableJobs.update { current -> current.map { if (it.id == id) transform(it) else it } }
        persistJobs()
    }
    private fun removeJob(id: String) {
        mutableJobs.update { current -> current.filterNot { it.id == id } }
        persistJobs()
    }
    @Synchronized
    private fun persistJobs() {
        val array = JSONArray()
        mutableJobs.value.forEach { job ->
            array.put(JSONObject().apply {
                put("boardId", job.boardId); put("threadNumber", job.threadNumber)
                put("title", job.title); put("startedAt", job.startedAt)
            })
        }
        prefs.edit().putString("jobs.v1", array.toString()).apply()
    }
    private fun restoreJobs(): List<ArchiveDownloadJob> {
        val raw = prefs.getString("jobs.v1", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                ArchiveDownloadJob(
                    o.getString("boardId"), o.getInt("threadNumber"), o.optString("title"),
                    o.optLong("startedAt"), error = "Загрузка прервана закрытием приложения. Нажмите «Повторить»."
                )
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        @Volatile private var instance: OfflineDownloadManager? = null

        fun getInstance(
            context: Context,
            threadRepository: ThreadRepository,
            mediaRepository: MediaRepository,
            archiveStore: OfflineArchiveStore
        ): OfflineDownloadManager = instance ?: synchronized(this) {
            instance ?: OfflineDownloadManager(context, threadRepository, mediaRepository, archiveStore).also {
                instance = it
            }
        }
    }
}
