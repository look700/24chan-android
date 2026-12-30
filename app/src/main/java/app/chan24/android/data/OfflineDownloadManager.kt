package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.MediaAttachment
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class ArchiveEstimate(val postCount: Int, val mediaCount: Int, val estimatedBytes: Long)
data class ArchiveConfirmation(
    val boardId: String, val threadNumber: Int, val title: String,
    val estimate: ArchiveEstimate, val isUpdate: Boolean
)
enum class DownloadJobType { ARCHIVE, MEDIA }

data class ArchiveDownloadJob(
    val boardId: String, val threadNumber: Int, val title: String, val startedAt: Long,
    val completedFiles: Int = 0, val totalFiles: Int = 0,
    val bytesDownloaded: Long = 0, val expectedBytes: Long = 0,
    val currentFileName: String? = null, val currentFileBytes: Long = 0L,
    val currentFileExpectedBytes: Long = 0L, val isPaused: Boolean = false,
    val isCancelling: Boolean = false, val error: String? = null,
    val jobType: DownloadJobType = DownloadJobType.ARCHIVE,
    val jobId: String? = null
) {
    val id: String get() = jobId ?: "${boardId}/${threadNumber}"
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
    private val prefs = SecurePrefs.open(appContext, "offline-download-recovery")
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
    private data class PendingMediaDownload(
        val boardId: String, val threadNumber: Int, val threadTitle: String,
        val postNumber: Int, val file: app.chan24.android.domain.MediaAttachment,
        val store: SavedMediaStore
    )
    private val mediaRequests = ConcurrentHashMap<String, PendingMediaDownload>()
    private val downloadSemaphore = Semaphore(permits = 2)

    init {
        // Media downloads outlive the thread screen. Restore their request metadata
        // and resume them when the application process recreates this manager.
        restoreMediaRequests().forEach { (id, request) ->
            mediaRequests[id] = request
            if (request.store.localFile(request.boardId, request.file.path) != null) {
                removeJob(id)
            } else {
                startMediaDownload(
                    request.boardId, request.threadNumber, request.threadTitle,
                    request.postNumber, request.file, request.store
                )
            }
        }
    }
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
                var lastProgressAt = 0L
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
                    var downloadedBytes = 0L
                    var downloaded = false
                    for (attempt in 0..2) {
                        val temporary = java.io.File.createTempFile("24chan-archive-", ".part", appContext.cacheDir)
                        try {
                            updateJob(id) { it.copy(currentFileName = file.name, currentFileBytes = 0L,
                                currentFileExpectedBytes = file.sizeKb.coerceAtLeast(0).toLong() * 1024L) }
                            downloadSemaphore.withPermit {
                                mediaRepository.downloadOriginalToFile(
                                    boardId = boardId,
                                    path = file.path,
                                    destination = temporary,
                                    onProgress = { received, contentLength ->
                                        val now = System.currentTimeMillis()
                                        if (now - lastProgressAt >= 120L || (contentLength > 0L && received >= contentLength)) {
                                            lastProgressAt = now
                                            updateJob(id) {
                                                it.copy(
                                                    bytesDownloaded = bytes + received,
                                                    expectedBytes = if (contentLength > 0L && it.expectedBytes < bytes + contentLength)
                                                        bytes + contentLength else it.expectedBytes,
                                                    currentFileBytes = received,
                                                    currentFileExpectedBytes = contentLength
                                                )
                                            }
                                        }
                                    },
                                    checkpoint = { pause.first { paused -> !paused } }
                                )
                            }
                            archiveStore.saveMediaFile(boardId, file.path, temporary)
                            downloadedBytes = temporary.length()
                            downloaded = true
                            break
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (attempt < 2) delay(500L * (attempt + 1))
                        } finally { temporary.delete() }
                    }
                    if (!downloaded) {
                        missing++
                        completed++
                        updateJob(id) { it.copy(completedFiles = completed, currentFileName = null,
                            currentFileBytes = 0L, currentFileExpectedBytes = 0L) }
                    } else {
                        completed++
                        bytes += downloadedBytes
                        updateJob(id) { it.copy(completedFiles = completed, bytesDownloaded = bytes,
                            currentFileName = null, currentFileBytes = 0L, currentFileExpectedBytes = 0L) }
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
                updateJob(id) { it.copy(error = error.message ?: "Ошибка офлайн-загрузки", isPaused = false, currentFileName = null, currentFileBytes = 0L, currentFileExpectedBytes = 0L) }
                persistJobs()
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

    fun startMediaDownload(
        boardId: String,
        threadNumber: Int,
        threadTitle: String,
        postNumber: Int,
        file: app.chan24.android.domain.MediaAttachment,
        savedMediaStore: SavedMediaStore
    ): Boolean {
        val canonical = MediaUrlResolver.resolve(boardId, file.path)?.toString() ?: return false
        if (savedMediaStore.localFile(boardId, file.path) != null) return false
        val id = "media:" + java.util.UUID.nameUUIDFromBytes(canonical.toByteArray(Charsets.UTF_8)).toString()
        if (running[id]?.isActive == true) return false
        mediaRequests[id] = PendingMediaDownload(boardId, threadNumber, threadTitle, postNumber, file, savedMediaStore)
        mutableJobs.update { current ->
            current.filterNot { it.id == id } + ArchiveDownloadJob(
                boardId = boardId, threadNumber = threadNumber,
                title = file.name.ifBlank { "Медиа из треда №$threadNumber" },
                startedAt = System.currentTimeMillis(), totalFiles = 1,
                expectedBytes = file.sizeKb.coerceAtLeast(0).toLong() * 1024L,
                currentFileName = file.name, jobType = DownloadJobType.MEDIA, jobId = id
            )
        }
        persistJobs()
        val pause = MutableStateFlow(false)
        pauseSignals[id] = pause
        val task = scope.launch(context = Dispatchers.IO, start = CoroutineStart.LAZY) {
            var temporary: java.io.File? = null
            try {
                downloadSemaphore.withPermit {
                    temporary = java.io.File.createTempFile("24chan-media-", ".part", appContext.cacheDir)
                    mediaRepository.downloadOriginalToFile(
                        boardId = boardId, path = file.path, destination = temporary!!,
                        onProgress = { received, contentLength ->
                            updateJob(id) {
                                it.copy(
                                    bytesDownloaded = received,
                                    expectedBytes = if (contentLength > 0L) contentLength else it.expectedBytes,
                                    currentFileBytes = received, currentFileExpectedBytes = contentLength
                                )
                            }
                        },
                        checkpoint = { pause.first { paused -> !paused } }
                    )
                }
                savedMediaStore.saveFromFile(
                    boardId, threadNumber, threadTitle, postNumber, file,
                    temporary ?: throw IOException("Файл загрузки потерян")
                )
                removeJob(id)
            } catch (cancelled: CancellationException) {
                removeJob(id)
                throw cancelled
            } catch (error: Exception) {
                updateJob(id) {
                    it.copy(
                        error = error.message ?: "Не удалось сохранить медиа",
                        currentFileName = null, currentFileBytes = 0L, currentFileExpectedBytes = 0L,
                        isPaused = false, isCancelling = false
                    )
                }
                persistJobs()
            } finally {
                temporary?.delete()
                pauseSignals.remove(id)
                running.remove(id)
                persistJobs()
            }
        }
        running[id] = task
        task.start()
        return true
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
        if (job.error == null) return
        if (job.jobType == DownloadJobType.MEDIA) {
            mediaRequests[id]?.let {
                startMediaDownload(it.boardId, it.threadNumber, it.threadTitle, it.postNumber, it.file, it.store)
            }
        } else start(job.boardId, job.threadNumber, job.title)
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
        mediaRequests.clear()
        pauseSignals.clear()
        persistJobs()
        archiveStore.removeAll()
    }

    private fun updateJob(id: String, transform: (ArchiveDownloadJob) -> ArchiveDownloadJob) {
        // Progress changes arrive several times per second. Keep them in memory; persist
        // only lifecycle transitions and terminal state to avoid synchronous prefs churn.
        mutableJobs.update { current -> current.map { if (it.id == id) transform(it) else it } }
    }
    private fun removeJob(id: String) {
        mutableJobs.update { current -> current.filterNot { it.id == id } }
        mediaRequests.remove(id)
        pauseSignals.remove(id)
        persistJobs()
    }
    @Synchronized
    private fun persistJobs() {
        val array = JSONArray()
        mutableJobs.value.forEach { job ->
            array.put(JSONObject().apply {
                put("boardId", job.boardId)
                put("threadNumber", job.threadNumber)
                put("title", job.title)
                put("startedAt", job.startedAt)
                put("jobType", job.jobType.name)
                put("jobId", job.id)
                if (job.jobType == DownloadJobType.MEDIA) {
                    mediaRequests[job.id]?.let { request ->
                        put("threadTitle", request.threadTitle)
                        put("postNumber", request.postNumber)
                        put("path", request.file.path)
                        put("thumbnail", request.file.thumbnail)
                        put("name", request.file.name)
                        put("sizeKb", request.file.sizeKb)
                        put("width", request.file.width)
                        put("height", request.file.height)
                        put("duration", request.file.duration)
                    }
                }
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
                val type = runCatching { DownloadJobType.valueOf(o.optString("jobType", "ARCHIVE")) }
                    .getOrDefault(DownloadJobType.ARCHIVE)
                ArchiveDownloadJob(
                    boardId = o.getString("boardId"),
                    threadNumber = o.getInt("threadNumber"),
                    title = o.optString("title"),
                    startedAt = o.optLong("startedAt"),
                    error = "Загрузка прервана закрытием приложения. Восстанавливаю задачу…",
                    jobType = type,
                    jobId = o.optString("jobId").takeIf { it.isNotBlank() && type == DownloadJobType.MEDIA }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun restoreMediaRequests(): List<Pair<String, PendingMediaDownload>> {
        val raw = prefs.getString("jobs.v1", null) ?: return emptyList()
        val store = SavedMediaStore.getInstance(appContext)
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                if (o.optString("jobType") != DownloadJobType.MEDIA.name) return@mapNotNull null
                val boardId = o.optString("boardId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val threadNumber = o.optInt("threadNumber").takeIf { it > 0 } ?: return@mapNotNull null
                val path = o.optString("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val jobId = o.optString("jobId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val file = MediaAttachment(
                    path = path,
                    thumbnail = o.optString("thumbnail"),
                    name = o.optString("name").ifBlank { path.substringAfterLast('/') },
                    sizeKb = o.optInt("sizeKb"),
                    width = o.optInt("width"),
                    height = o.optInt("height"),
                    duration = o.optString("duration")
                )
                jobId to PendingMediaDownload(
                    boardId = boardId,
                    threadNumber = threadNumber,
                    threadTitle = o.optString("threadTitle").ifBlank { o.optString("title") },
                    postNumber = o.optInt("postNumber"),
                    file = file,
                    store = store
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
