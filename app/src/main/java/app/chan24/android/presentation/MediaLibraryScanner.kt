package app.chan24.android.presentation

import app.chan24.android.data.ThreadBookmark
import app.chan24.android.data.ThreadHistoryEntry
import app.chan24.android.data.OfflineArchiveEntry
import app.chan24.android.data.SecurePrefs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import java.io.File
import java.util.Locale
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.OfflineArchiveStore
import app.chan24.android.data.OfflineDownloadManager
import app.chan24.android.data.SavedMediaEntry
import app.chan24.android.data.SavedMediaStore
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.domain.MediaKind
import app.chan24.android.domain.MediaAttachment
import app.chan24.android.domain.ThreadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Rows for threads saved as offline archives (Media > Downloaded). Runs on IO; returns sorted, merged rows. */
internal suspend fun scanArchivedMedia(
    archives: List<OfflineArchiveEntry>,
    archiveStore: OfflineArchiveStore,
    mediaRepository: MediaRepository
): List<CachedMediaRow> {
    val indexed = mutableListOf<CachedMediaRow>()
    for (batch in archives.chunked(3)) {
        val results = coroutineScope {
            batch.map { entry ->
                async(Dispatchers.IO) {
                    val snapshot = archiveStore.readThread(entry.boardId, entry.threadNumber)
                        ?: return@async emptyList()
                    snapshot.posts.flatMap { post ->
                        post.files.mapNotNull { file ->
                            if (!MediaLibraryStoragePolicy.includesDownloadedMedia(file.kind)) return@mapNotNull null
                            val localFile = archiveStore.localMediaFile(entry.boardId, file.path)
                                ?: return@mapNotNull null
                            CachedMediaRow(
                                id = mediaRepository.resolveMediaUrl(entry.boardId, file.path) ?: "${entry.boardId}/${file.path}",
                                path = file.path, boardId = entry.boardId, threadNumber = entry.threadNumber,
                                threadTitle = entry.title, postNumber = post.number,
                                name = file.name, sizeKb = file.sizeKb, kind = file.kind,
                                timestamp = post.timestamp,
                                sources = listOf(MediaSourceReference(entry.boardId, entry.threadNumber, entry.title, post.number, post.timestamp, 0, "Офлайн")),
                                localFilePath = localFile.absolutePath
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        results.forEach(indexed::addAll)
    }
    return withContext(Dispatchers.Default) {
        mergeMediaRows(indexed).sortedWith(
            compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
        )
    }
}

/** Rows for cached media of bookmarked, archived and visited threads (Media > Cache). Publishes partial results via [onPartial]. */
internal suspend fun scanCachedMedia(
    archives: List<OfflineArchiveEntry>,
    bookmarks: List<ThreadBookmark>,
    history: List<ThreadHistoryEntry>,
    threadRepository: ThreadRepository,
    archiveStore: OfflineArchiveStore,
    mediaRepository: MediaRepository,
    onPartial: (List<CachedMediaRow>) -> Unit
): List<CachedMediaRow> {
    val archiveKeys = archives.mapTo(hashSetOf()) { "${it.boardId}/${it.threadNumber}" }
    val bookmarkKeys = bookmarks.mapTo(hashSetOf()) { "${it.boardId}/${it.number}" }
    val threads = (archives.map { Triple(it.boardId, it.threadNumber, it.title) } +
        bookmarks.map { Triple(it.boardId, it.number, it.title) } +
        history.map { Triple(it.boardId, it.number, it.title) })
        .distinctBy { "${it.first}/${it.second}" }
    val indexed = mutableListOf<CachedMediaRow>()
    var lastPublish = System.currentTimeMillis()
    for (batch in threads.chunked(3)) {
        val results = coroutineScope {
            batch.map { (board, number, title) ->
                async(Dispatchers.IO) {
                    val snapshot = threadRepository.cachedThread(board, number) ?: return@async emptyList()
                    snapshot.posts.flatMap { post ->
                        post.files.mapNotNull { file ->
                            val hasOriginalCache = mediaRepository.isOriginalCached(board, file.path)
                            val hasOfflineArchive = archiveStore.localMediaFile(board, file.path) != null
                            if (!MediaLibraryStoragePolicy.includesCachedMedia(
                                    kind = file.kind,
                                    hasOriginalCache = hasOriginalCache,
                                    hasOfflineArchive = hasOfflineArchive
                                )) return@mapNotNull null
                            val localFile = mediaRepository.localOriginalFile(board, file.path)
                            CachedMediaRow(
                                id = mediaRepository.resolveMediaUrl(board, file.path) ?: "${board}/${file.path}",
                                path = file.path,
                                boardId = board,
                                threadNumber = number,
                                threadTitle = title,
                                postNumber = post.number,
                                name = file.name,
                                sizeKb = file.sizeKb,
                                kind = file.kind,
                                timestamp = post.timestamp,
                                sources = listOf(MediaSourceReference(
                                    board, number, title, post.number, post.timestamp,
                                    when {
                                        "${board}/${number}" in archiveKeys -> 0
                                        "${board}/${number}" in bookmarkKeys -> 1
                                        else -> 3
                                    },
                                    when {
                                        "${board}/${number}" in archiveKeys -> "Офлайн"
                                        "${board}/${number}" in bookmarkKeys -> "Закладки"
                                        else -> "История"
                                    }
                                )),
                                localFilePath = localFile?.absolutePath
                            )
                        }
                    }
                }
            }.awaitAll()
        }
        results.forEach(indexed::addAll)
        val tick = System.currentTimeMillis()
        if (indexed.isNotEmpty() && tick - lastPublish > 1500L) {
            lastPublish = tick
            val partial = indexed.toList()
            onPartial(withContext(Dispatchers.Default) {
                mergeMediaRows(partial).sortedByDescending { it.timestamp }
            })
        }
    }
    return withContext(Dispatchers.Default) {
        mergeMediaRows(indexed).sortedWith(
            compareByDescending<CachedMediaRow> { it.timestamp }.thenBy { it.name.lowercase() }
        )
    }
}
