package app.chan24.android.domain

data class ThreadAttachment(
    val url: String,
    val thumbnailUrl: String,
    val name: String,
    val sizeKb: Int,
    val width: Int = 0,
    val height: Int = 0
)

data class CatalogThread(
    val id: Int,
    val subject: String,
    val comment: String,
    val attachments: List<ThreadAttachment>,
    val postsCount: Int,
    val filesCount: Int,
    val views: Int,
    val timestamp: Long
) {
    val title: String
        get() = subject.ifBlank {
            comment.lineSequence().firstOrNull()?.take(60)?.takeIf(String::isNotBlank)
                ?: "Тред №$id"
        }
}

enum class CatalogSort(val title: String) {
    BUMP("По бампу"), NEWEST("Новые"), REPLIES("По ответам"), FILES("По файлам"), VIEWS("По просмотрам");

    fun order(threads: List<CatalogThread>, ascending: Boolean = false): List<CatalogThread> {
        val ordered = when (this) {
            BUMP -> threads
            NEWEST -> threads.sortedByDescending(CatalogThread::id)
            REPLIES -> threads.sortedWith(compareByDescending<CatalogThread> { it.postsCount }.thenByDescending { it.id })
            FILES -> threads.sortedWith(compareByDescending<CatalogThread> { it.filesCount }.thenByDescending { it.id })
            VIEWS -> threads.sortedWith(compareByDescending<CatalogThread> { it.views }.thenByDescending { it.id })
        }
        return if (ascending) ordered.asReversed() else ordered
    }
}

interface CatalogRepository {
    suspend fun loadCatalog(boardId: String, byNumber: Boolean): List<CatalogThread>
    suspend fun cachedCatalog(boardId: String, byNumber: Boolean): List<CatalogThread>? = null
}
