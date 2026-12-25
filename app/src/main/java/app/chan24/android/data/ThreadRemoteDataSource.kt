package app.chan24.android.data

import app.chan24.android.domain.ThreadPost
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

internal data class RemoteThreadResult(
    val posts: List<ThreadPost>?,
    val rawPayload: String?,
    val lastModified: String?,
    val notModified: Boolean
)

class ThreadRemoteDataSource(private val http: HttpClient) {
    suspend fun fetch(boardId: String, threadNumber: Int, lastModified: String? = null): RemoteThreadResult {
        require(threadNumber > 0) { "Некорректный номер треда" }
        return if (boardId.startsWith("4:")) {
            val board = boardId.removePrefix("4:")
            require(board.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски 4chan" }
            val response = http.getResponse("https://a.4cdn.org/$board/thread/$threadNumber.json", lastModified)
            if (response.statusCode == 304) RemoteThreadResult(null, null, response.lastModified, true)
            else {
                val raw = response.body ?: throw IllegalStateException("Пустой ответ 4chan")
                RemoteThreadResult(ThreadParser.parseFourChan(raw, boardId), raw, response.lastModified, false)
            }
        } else {
            require(boardId.matches(Regex("[a-z0-9]+"))) { "Некорректный идентификатор доски 2ch" }
            val raw = http.get("https://2ch.su/$boardId/res/$threadNumber.json")
            RemoteThreadResult(ThreadParser.parseTwoChan(raw), raw, null, false)
        }
    }

    suspend fun fetchTwoChanDelta(boardId: String, threadNumber: Int, lastPostNumber: Int): String {
        require(!boardId.startsWith("4:") && boardId.matches(Regex("[a-z0-9]+")))
        require(threadNumber > 0 && lastPostNumber > 0)
        return http.get("https://2ch.su/api/mobile/v2/after/$boardId/$threadNumber/$lastPostNumber")
    }

    fun mergeTwoChan(existing: String, delta: String): String {
        val root = Json.parseToJsonElement(existing).jsonObject
        val oldThreads = root["threads"]?.jsonArray
            ?: throw IllegalArgumentException("Повреждён кэш треда 2ch")
        val oldPosts = oldThreads.firstOrNull()?.jsonObject?.get("posts")?.jsonArray
            ?: throw IllegalArgumentException("В кэше 2ch отсутствуют посты")
        val deltaRoot = Json.parseToJsonElement(delta).jsonObject
        val result = deltaRoot["result"]?.jsonPrimitive?.content?.toIntOrNull()
        require(result == 1) { "Инкрементальный API 2ch вернул неуспешный результат" }
        val deltaPosts = deltaRoot["posts"]?.jsonArray
            ?: throw IllegalArgumentException("В ответе обновления 2ch отсутствуют посты")
        val merged = linkedMapOf<Int, JsonElement>()
        (oldPosts + deltaPosts).forEach { element ->
            val post = element as? JsonObject ?: return@forEach
            val number = post["num"]?.jsonPrimitive?.content?.toIntOrNull()
            if (number != null && number > 0) merged[number] = post
        }
        require(merged.isNotEmpty()) { "После обновления тред 2ch оказался пустым" }
        return buildJsonObject {
            put("threads", buildJsonArray {
                add(buildJsonObject {
                    put("posts", buildJsonArray { merged.toSortedMap().values.forEach(::add) })
                })
            })
        }.toString()
    }
}
