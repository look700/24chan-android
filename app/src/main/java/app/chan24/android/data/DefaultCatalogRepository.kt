package app.chan24.android.data

import app.chan24.android.domain.CatalogRepository
import app.chan24.android.domain.CatalogThread

class DefaultCatalogRepository(
    private val remote: CatalogRemoteDataSource,
    private val cache: CatalogCache? = null
) : CatalogRepository {
    override suspend fun loadCatalog(boardId: String, byNumber: Boolean): List<CatalogThread> {
        val threads = remote.load(boardId, byNumber)
        cache?.write(boardId, byNumber, threads)
        return threads
    }

    override suspend fun cachedCatalog(boardId: String, byNumber: Boolean): List<CatalogThread>? =
        cache?.read(boardId, byNumber)
}
