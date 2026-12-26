package app.chan24.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import app.chan24.android.domain.CatalogThread
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.regex.Pattern
import java.util.concurrent.ConcurrentHashMap

enum class ContentFilterField(val title: String, val raw: String) {
    POST_TEXT("Текст поста", "postText"),
    AUTHOR("Автор: имя / tripcode / ID / страна", "author"),
    THREAD_TEXT("Заголовок и текст треда", "threadText"),
    MEDIA_NAME("Имя файла / путь вложения", "mediaName"),
    MEDIA_TYPE("Тип вложения", "mediaType");

    companion object {
        fun from(raw: String?): ContentFilterField = entries.firstOrNull { it.raw == raw } ?: POST_TEXT
    }
}

data class ContentFilterRule(
    val id: String = UUID.randomUUID().toString(),
    val pattern: String,
    val field: ContentFilterField,
    val board: String = "",
    val usesRegex: Boolean = false,
    val isEnabled: Boolean = true
)

data class ContentFilterState(
    val hiddenWords: List<String> = emptyList(),
    val hiddenThreads: Set<String> = emptySet(),
    val collapsedThreads: Set<String> = emptySet(),
    val exceptions: Set<String> = emptySet(),
    val rules: List<ContentFilterRule> = emptyList()
)

class ContentFilterStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("content-filters", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(readState())
    val state = mutableState.asStateFlow()

    @Synchronized
    fun reload() { mutableState.value = readState() }

    @Synchronized
    private fun readState(): ContentFilterState {
        val words = prefs.getString("hiddenWords", null)?.let { JSONArray(it) }.toStringList()
        val hidden = prefs.getString("hiddenThreads", null)?.let { JSONArray(it) }.toStringSet()
        val collapsed = prefs.getString("collapsedThreads", null)?.let { JSONArray(it) }.toStringSet()
        val exceptions = prefs.getString("exceptions", null)?.let { JSONArray(it) }.toStringSet()
        val rules = prefs.getString("rules", null)?.let { JSONArray(it) }?.let { array ->
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val pattern = item.optString("pattern").takeIf(String::isNotBlank) ?: continue
                    add(ContentFilterRule(
                        id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                        pattern = pattern,
                        field = ContentFilterField.from(item.optString("field")),
                        board = item.optString("board"),
                        usesRegex = item.optBoolean("usesRegex", false),
                        isEnabled = item.optBoolean("isEnabled", true)
                    ))
                }
            }
        }.orEmpty()
        return ContentFilterState(words.distinct(), hidden, collapsed, exceptions, rules)
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList { for (i in 0 until length()) optString(i).takeIf(String::isNotBlank)?.let(::add) }
    }

    private fun JSONArray?.toStringSet(): Set<String> = toStringList().toSet()

    @Synchronized
    private fun update(transform: (ContentFilterState) -> ContentFilterState) {
        val next = transform(mutableState.value)
        mutableState.value = next
        val words = JSONArray().apply { next.hiddenWords.forEach { put(it) } }
        val hidden = JSONArray().apply { next.hiddenThreads.sorted().forEach { put(it) } }
        val collapsed = JSONArray().apply { next.collapsedThreads.sorted().forEach { put(it) } }
        val exceptions = JSONArray().apply { next.exceptions.sorted().forEach { put(it) } }
        val rules = JSONArray().apply {
            next.rules.forEach { rule ->
                put(JSONObject().apply {
                    put("id", rule.id)
                    put("pattern", rule.pattern)
                    put("field", rule.field.raw)
                    put("board", rule.board)
                    put("usesRegex", rule.usesRegex)
                    put("isEnabled", rule.isEnabled)
                })
            }
        }
        prefs.edit()
            .putString("hiddenWords", words.toString())
            .putString("hiddenThreads", hidden.toString())
            .putString("collapsedThreads", collapsed.toString())
            .putString("exceptions", exceptions.toString())
            .putString("rules", rules.toString())
            .apply()
    }

    fun addHiddenWord(value: String) {
        val word = value.trim()
        if (word.isEmpty()) return
        update { state -> if (state.hiddenWords.any { it.equals(word, true) }) state else state.copy(hiddenWords = state.hiddenWords + word) }
    }

    fun removeHiddenWord(value: String) = update { it.copy(hiddenWords = it.hiddenWords.filterNot { word -> word == value }) }
    fun clearHiddenThreads() = update { it.copy(hiddenThreads = emptySet()) }
    fun clearCollapsedThreads() = update { it.copy(collapsedThreads = emptySet()) }

    fun hideThread(boardId: String, number: Int) {
        if (number <= 0) return
        update { it.copy(hiddenThreads = it.hiddenThreads + (boardId + "/" + number)) }
    }

    fun toggleCollapsedThread(boardId: String, number: Int) {
        if (number <= 0) return
        val id = boardId + "/" + number
        update { it.copy(collapsedThreads = if (id in it.collapsedThreads) it.collapsedThreads - id else it.collapsedThreads + id) }
    }

    fun addException(boardId: String, postNumber: Int) {
        if (postNumber <= 0) return
        val id = boardId + "/" + postNumber
        update { it.copy(exceptions = it.exceptions + id) }
    }

    fun addRule(rule: ContentFilterRule) {
        val normalized = rule.copy(pattern = rule.pattern.trim(), board = rule.board.trim().trim('/'))
        if (normalized.pattern.isEmpty()) return
        if (normalized.usesRegex && !ContentFilterEvaluator.isValidRegex(normalized.pattern)) return
        update { it.copy(rules = it.rules + normalized) }
    }

    fun setRuleEnabled(id: String, enabled: Boolean) = update {
        it.copy(rules = it.rules.map { rule -> if (rule.id == id) rule.copy(isEnabled = enabled) else rule })
    }

    fun removeRule(id: String) = update { it.copy(rules = it.rules.filterNot { rule -> rule.id == id }) }

    companion object {
        @Volatile private var instance: ContentFilterStore? = null
        fun getInstance(context: Context): ContentFilterStore =
            instance ?: synchronized(this) {
                instance ?: ContentFilterStore(context).also { instance = it }
            }
    }
}

class ContentFilterEvaluator(
    private val board: String,
    private val state: ContentFilterState
) {
    private val applicableRules = state.rules.filter { rule ->
        rule.isEnabled && rule.pattern.isNotEmpty() &&
            (rule.board.isBlank() || rule.board.equals(board, ignoreCase = true))
    }

    fun isHidden(thread: CatalogThread): Boolean {
        if (board + "/" + thread.id in state.hiddenThreads) return true
        if (state.hiddenWords.any { word ->
                thread.subject.contains(word, true) || thread.comment.contains(word, true)
            }) return true
        val text = thread.subject + "\n" + thread.comment
        return applicableRules.any { it.field == ContentFilterField.THREAD_TEXT && it.matches(text) }
    }

    fun isHidden(post: ThreadPost): Boolean {
        if (board + "/" + post.number in state.exceptions) return false
        if (applicableRules.any { it.field == ContentFilterField.POST_TEXT && it.matches(post.subject + "\n" + post.plainText) }) return true
        val authorValues = listOfNotNull(
            post.name, post.trip, post.posterId, post.countryCode, post.countryName,
            post.boardFlagCode, post.boardFlagName, post.capcode
        )
        if (applicableRules.any { rule -> rule.field == ContentFilterField.AUTHOR && authorValues.any { value -> rule.matches(value) } }) return true
        if (post.files.isNotEmpty()) {
            if (applicableRules.any { rule -> rule.field == ContentFilterField.MEDIA_NAME && post.files.any { rule.matches(it.name + "\n" + it.path) } }) return true
            if (applicableRules.any { rule ->
                    rule.field == ContentFilterField.MEDIA_TYPE && post.files.any { file ->
                        rule.matches(when (file.kind) {
                            MediaKind.IMAGE -> "изображение"
                            MediaKind.GIF -> "gif"
                            MediaKind.VIDEO -> "видео"
                            MediaKind.AUDIO -> "аудио"
                            MediaKind.VLC -> if (file.extension in setOf("ogg", "opus", "flac")) "аудио" else "видео"
                            MediaKind.OTHER -> "прочее"
                        })
                    }
                }) return true
        }
        return false
    }

    private fun ContentFilterRule.matches(value: String): Boolean {
        if (pattern.isEmpty()) return false
        if (!usesRegex) return value.contains(pattern, ignoreCase = true)
        if (value.length > 20_000) return false
        val compiled = compileSafeRegex(pattern) ?: return false
        return compiled.matcher(value).find()
    }

    companion object {
        private val regexCache = ConcurrentHashMap<String, Pattern>()
        fun isValidRegex(pattern: String): Boolean = compileSafeRegex(pattern) != null
        private fun compileSafeRegex(pattern: String): Pattern? {
            if (pattern.isBlank() || pattern.length > 128) return null
            regexCache[pattern]?.let { return it }
            val risky = listOf(
                Regex("""\([^)]*[+*][^)]*\)[+*{]"""),
                Regex("""\([^)]*\|[^)]*\)[+*{]""")
            )
            if (risky.any { it.containsMatchIn(pattern) }) return null
            val compiled = runCatching { Pattern.compile(pattern, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE) }.getOrNull()
                ?: return null
            if (regexCache.size > 128) regexCache.clear()
            regexCache.putIfAbsent(pattern, compiled)
            return compiled
        }
    }
}
