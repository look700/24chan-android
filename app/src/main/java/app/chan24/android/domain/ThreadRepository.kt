package app.chan24.android.domain

interface ThreadRepository {
    /**
     * Loads a fresh snapshot while optionally publishing the parsed HTTP-cache snapshot first.
     * The callback avoids making the reader parse the same cached payload in a separate call
     * immediately before loadThread parses it again for conditional/delta synchronization.
     */
    suspend fun loadThread(
        boardId: String,
        threadNumber: Int,
        forceFullRefresh: Boolean = false,
        onCachedSnapshot: suspend (ThreadSnapshot?) -> Unit = {}
    ): ThreadSnapshot

    suspend fun cachedThread(boardId: String, threadNumber: Int): ThreadSnapshot?
}
