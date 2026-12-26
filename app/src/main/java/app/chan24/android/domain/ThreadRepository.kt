package app.chan24.android.domain

interface ThreadRepository {
    suspend fun loadThread(boardId: String, threadNumber: Int, forceFullRefresh: Boolean = false): ThreadSnapshot
    suspend fun cachedThread(boardId: String, threadNumber: Int): ThreadSnapshot?
}
