package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.ThreadRepository
import app.chan24.android.domain.ThreadSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class DefaultThreadRepository(context: Context, private val remote: ThreadRemoteDataSource) : ThreadRepository {
    private val cache = ThreadCache(context.applicationContext)
    private val locks = KeyedMutex<String>()

    override suspend fun cachedThread(boardId: String, threadNumber: Int): ThreadSnapshot? =
        locks.withLock("$boardId/$threadNumber") {
            val cached = cache.read(boardId, threadNumber) ?: return@withLock null
            val posts = parseCachedOrNull(boardId, cached.rawPayload) ?: run {
                // Keep invalidation serialized with loadThread(): otherwise a stale read
                // could delete a newer snapshot written by a concurrent network refresh.
                cache.invalidate(boardId, threadNumber)
                return@withLock null
            }
            ThreadSnapshot(boardId, threadNumber, posts, cached.lastFullRefreshAt)
        }

    override suspend fun loadThread(
        boardId: String,
        threadNumber: Int,
        forceFullRefresh: Boolean,
        onCachedSnapshot: suspend (ThreadSnapshot?) -> Unit
    ): ThreadSnapshot = locks.withLock("$boardId/$threadNumber") {
        val now = System.currentTimeMillis()
        val cached = cache.read(boardId, threadNumber)
        val cachedPosts = cached?.let { parseCachedOrNull(boardId, it.rawPayload) }
        if (cached != null && cachedPosts == null) cache.invalidate(boardId, threadNumber)

        // Publish this exact parsed cache snapshot to the reader before network I/O.
        // The same parsed posts are then reused below for 304/delta handling.
        val cachedSnapshot = cachedPosts?.let {
            ThreadSnapshot(boardId, threadNumber, it, cached.lastFullRefreshAt)
        }
        onCachedSnapshot(cachedSnapshot)

        if (boardId.startsWith("4:")) {
                val validator = if (cachedPosts != null && !forceFullRefresh) cached?.lastModified else null
                val response = remote.fetch(boardId, threadNumber, validator)
                if (response.notModified) {
                    if (cachedPosts != null && cached != null)
                        return@withLock ThreadSnapshot(boardId, threadNumber, cachedPosts, cached.lastFullRefreshAt)
                    val recovered = remote.fetch(boardId, threadNumber, null)
                    val raw = recovered.rawPayload ?: throw EmptyHttpResponseException()
                    val posts = recovered.posts ?: parse(boardId, raw)
                    cache.write(boardId, threadNumber, raw, recovered.lastModified)
                    return@withLock ThreadSnapshot(boardId, threadNumber, posts, now)
                }
                val raw = response.rawPayload ?: throw EmptyHttpResponseException()
                val posts = response.posts ?: parse(boardId, raw)
                cache.write(boardId, threadNumber, raw, response.lastModified)
                return@withLock ThreadSnapshot(boardId, threadNumber, posts, now)
            }

            val lastFull = cached?.lastFullRefreshAt ?: 0L
            val needsFull = forceFullRefresh || cachedPosts == null || lastFull <= 0L ||
                now - lastFull >= FULL_REFRESH_INTERVAL_MS
            if (!needsFull && cachedPosts != null && cached != null) {
                try {
                    val lastNumber = cachedPosts.lastOrNull()?.number
                        ?: throw IllegalStateException("В кэше 2ch отсутствуют посты")
                    val delta = remote.fetchTwoChanDelta(boardId, threadNumber, lastNumber)
                    val deltaPosts = withContext(Dispatchers.Default) { ThreadParser.parseTwoChanDelta(delta) }
                    val mergedRaw = withContext(Dispatchers.Default) { remote.mergeTwoChan(cached.rawPayload, delta) }
                    val posts = withContext(Dispatchers.Default) {
                        mergeTwoChanPosts(cachedPosts, deltaPosts)
                    }
                    cache.write(boardId, threadNumber, mergedRaw)
                    return@withLock ThreadSnapshot(boardId, threadNumber, posts, lastFull)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val endpointUnavailable = error is IllegalArgumentException ||
                        error is IllegalStateException || error is EmptyHttpResponseException ||
                        (error is HttpStatusException && error.statusCode in setOf(404, 405))
                    if (!endpointUnavailable) throw error
                    // Mirrors iOS: only unavailable/invalid incremental responses trigger a full fetch.
                }
            }

            val response = remote.fetch(boardId, threadNumber)
            val raw = response.rawPayload ?: throw EmptyHttpResponseException()
            val posts = response.posts ?: parse(boardId, raw)
            cache.write(boardId, threadNumber, raw, fullRefreshAt = now)
            ThreadSnapshot(boardId, threadNumber, posts, now)
        }


    /** Applies a 2ch delta without reparsing every previously cached post. */
    private fun mergeTwoChanPosts(
        existing: List<app.chan24.android.domain.ThreadPost>,
        delta: List<app.chan24.android.domain.ThreadPost>
    ): List<app.chan24.android.domain.ThreadPost> {
        if (delta.isEmpty()) return existing
        val merged = existing.associateByTo(sortedMapOf()) { it.number }
        delta.forEach { merged[it.number] = it }
        return merged.values.toList()
    }

    /** Cached payloads are untrusted persisted data; cancellation must still propagate. */
    private suspend fun parseCachedOrNull(boardId: String, raw: String) = try {
        parse(boardId, raw)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** JSON decoding and domain mapping can be substantial for large threads. */
    private suspend fun parse(boardId: String, raw: String) = withContext(Dispatchers.Default) {
        if (boardId.startsWith("4:")) ThreadParser.parseFourChan(raw, boardId)
        else ThreadParser.parseTwoChan(raw)
    }

    companion object { private const val FULL_REFRESH_INTERVAL_MS = 15 * 60 * 1000L }
}
