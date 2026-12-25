package app.chan24.android.data

import app.chan24.android.domain.CatalogRepository
import app.chan24.android.domain.CatalogThread

class DefaultCatalogRepository(private val remote: CatalogRemoteDataSource) : CatalogRepository {
    override suspend fun loadCatalog(boardId: String, byNumber: Boolean): List<CatalogThread> =
        remote.load(boardId, byNumber)
}
