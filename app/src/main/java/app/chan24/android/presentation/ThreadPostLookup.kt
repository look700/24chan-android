package app.chan24.android.presentation

import app.chan24.android.domain.ThreadPost

data class ThreadPostLookup(
    val byNumber: Map<Int, ThreadPost>,
    val replies: Map<Int, List<Int>>,
    val firstNumber: Int?
)

enum class BranchMode { POST, REPLIES }

data class BranchNode(val number: Int, val mode: BranchMode)

object ThreadPostLookupBuilder {
    fun build(posts: List<ThreadPost>): ThreadPostLookup {
        val byNumber = posts.associateBy { it.number }
        val replies = mutableMapOf<Int, MutableSet<Int>>()
        posts.forEach { post ->
            post.references.asSequence()
                .filter { it > 0 && it != post.number && it in byNumber }
                .distinct()
                .forEach { referenced ->
                    // Keep inserts cheap; sort each reply list once after indexing.
                    replies.getOrPut(referenced) { linkedSetOf() }.add(post.number)
                }
        }
        return ThreadPostLookup(
            byNumber = byNumber,
            replies = replies.mapValues { (_, values) -> values.sorted() },
            firstNumber = posts.firstOrNull()?.number
        )
    }
}

object BranchNavigationPath {
    fun updated(current: List<BranchNode>, initial: BranchNode, target: BranchNode): List<BranchNode> {
        if (target == initial) return emptyList()
        val existingIndex = current.indexOf(target)
        if (existingIndex >= 0) return current.take(existingIndex + 1)
        return current + target
    }
}

object RenderedPostReferences {
    private val referenceRegex = Regex(">>\\s*(\\d+)(?!\\d)")

    fun missing(references: List<Int>, renderedText: String): List<Int> {
        if (references.isEmpty()) return emptyList()
        val rendered = referenceRegex.findAll(renderedText)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toHashSet()
        return references.distinct().filterNot(rendered::contains)
    }
}

object ThreadPostSearch {
    fun matches(post: ThreadPost, rawQuery: String): Boolean {
        val query = rawQuery.trim()
        if (query.isEmpty()) return true
        val referenceQuery = when {
            query.startsWith(">>") -> query.drop(2)
            query.startsWith("#") -> query.drop(1)
            else -> ""
        }
        referenceQuery.toIntOrNull()?.takeIf { it > 0 }?.let { return it in post.references }
        query.toIntOrNull()?.takeIf { it > 0 }?.let { return post.number == it }
        return post.plainText.contains(query, ignoreCase = true) ||
            post.subject.contains(query, ignoreCase = true) ||
            post.name.contains(query, ignoreCase = true) ||
            post.files.any { file ->
                file.name.contains(query, ignoreCase = true) ||
                    file.path.contains(query, ignoreCase = true) ||
                    file.id.contains(query, ignoreCase = true)
            }
    }
}


object PostWebLinkBuilder {
    fun url(boardId: String, threadNumber: Int, postNumber: Int): String? {
        if (threadNumber <= 0 || postNumber <= 0) return null
        return if (boardId.startsWith("4:")) {
            val board = boardId.removePrefix("4:")
            if (!board.matches(Regex("[a-z0-9]+"))) null
            else "https://boards.4chan.org/$board/thread/$threadNumber#p$postNumber"
        } else {
            if (!boardId.matches(Regex("[a-z0-9_]{1,32}"))) null
            else "https://2ch.su/$boardId/res/$threadNumber.html#$postNumber"
        }
    }
}

fun replyCountLabel(count: Int): String {
    val safe = count.coerceAtLeast(0)
    val lastTwo = safe % 100
    val last = safe % 10
    val noun = when {
        lastTwo in 11..14 -> "ответов"
        last == 1 -> "ответ"
        last in 2..4 -> "ответа"
        else -> "ответов"
    }
    return "$safe $noun"
}
