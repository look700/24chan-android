package app.chan24.android.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.nio.charset.StandardCharsets

data class BackupPayload(
    val createdAt: Long,
    val stores: Map<String, Map<String, Any>>
) {
    val valueCount: Int get() = stores.values.sumOf { it.size }
}

object BackupCodec {
    const val FORMAT_VERSION = 1
    const val MAX_BYTES = 10 * 1024 * 1024
    const val MAX_VALUES = 10_000
    private const val MAX_STORES = 12
    private const val MAX_STRING_LENGTH = 1_000_000
    private const val MAX_SET_ITEMS = 1_000
    private const val MAX_KEY_LENGTH = 256

    val allowedStores = setOf(
        "app-settings",
        "app-navigation",
        "board-library",
        "thread-library",
        "content-filters",
        "combined-catalogs",
        "my-posts",
        "catalog-saved-searches",
        "media-library-settings",
        "thread-collections"
    )

    fun isAllowedKey(key: String): Boolean {
        if (key.isBlank() || key.length > MAX_KEY_LENGTH) return false
        val normalized = key.lowercase()
        val forbidden = listOf(
            "password", "passcode", "cookie", "token", "session", "secret",
            "credential", "authorization", "passloggedin", "postsubmissionuncertain",
            "appLog", "offlineArchive", "offlineDownloadRecovery",
            "savedMediaEntries", "composeDraftLibrary"
        )
        if (normalized == "host" || forbidden.any { normalized.contains(it.lowercase()) }) return false
        return !normalized.startsWith("draft") &&
            !normalized.startsWith("fourchandraft")
    }

    fun encode(source: Map<String, Map<String, Any>>, createdAt: Long = System.currentTimeMillis()): ByteArray {
        val storesObject = linkedMapOf<String, JsonElement>()
        var count = 0
        source.toSortedMap().forEach storeLoop@ { (storeName, values) ->
            if (storeName !in allowedStores) return@storeLoop
            val storeObject = linkedMapOf<String, JsonElement>()
            values.toSortedMap().forEach valueLoop@ { (key, value) ->
                if (!isAllowedKey(key)) return@valueLoop
                val encoded = encodeValue(value) ?: return@valueLoop
                storeObject[key] = encoded
                count++
                if (count > MAX_VALUES) throw IOException("Слишком много значений в резервной копии.")
            }
            storesObject[storeName] = JsonObject(storeObject)
        }
        if (storesObject.size > MAX_STORES) throw IOException("Слишком много разделов в резервной копии.")
        val root = buildJsonObject {
            put("app", JsonPrimitive("24chan"))
            put("format", JsonPrimitive(FORMAT_VERSION))
            put("createdAt", JsonPrimitive(createdAt))
            put("stores", JsonObject(storesObject))
        }
        val bytes = root.toString().toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_BYTES) throw IOException("Резервная копия превышает 10 МБ.")
        return bytes
    }

    fun decode(bytes: ByteArray): BackupPayload {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw IOException("Размер резервной копии недопустим.")
        val root = try {
            Json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8)) as? JsonObject
                ?: throw IOException("Корневой объект резервной копии повреждён.")
        } catch (error: Exception) {
            if (error is IOException) throw error
            throw IOException("Файл резервной копии повреждён.", error)
        }
        val app = root["app"]?.asString("app")
        val format = root["format"]?.asInt("format")
        if (app != "24chan" || format != FORMAT_VERSION) {
            throw IOException("Формат резервной копии не поддерживается.")
        }
        val storesObject = root["stores"] as? JsonObject
            ?: throw IOException("В резервной копии отсутствуют данные.")
        if (storesObject.size > MAX_STORES) throw IOException("Слишком много разделов в резервной копии.")
        var count = 0
        val stores = linkedMapOf<String, Map<String, Any>>()
        storesObject.forEach { (storeName, element) ->
            if (storeName !in allowedStores) throw IOException("В резервной копии найден неизвестный раздел.")
            val objectForStore = element as? JsonObject
                ?: throw IOException("Раздел резервной копии повреждён.")
            val values = linkedMapOf<String, Any>()
            objectForStore.forEach { (key, wrapperElement) ->
                if (!isAllowedKey(key)) throw IOException("Резервная копия содержит запрещённый ключ.")
                val wrapper = wrapperElement as? JsonObject
                    ?: throw IOException("Значение резервной копии повреждено.")
                values[key] = decodeValue(wrapper)
                count++
                if (count > MAX_VALUES) throw IOException("Слишком много значений в резервной копии.")
            }
            stores[storeName] = values
        }
        val createdAt = root["createdAt"]?.asLong("createdAt") ?: 0L
        return BackupPayload(createdAt, stores)
    }

    private fun encodeValue(value: Any): JsonObject? {
        val type: String
        val encoded: JsonElement = when (value) {
            is String -> {
                if (value.length > MAX_STRING_LENGTH) return null
                type = "string"
                JsonPrimitive(value)
            }
            is Boolean -> {
                type = "boolean"
                JsonPrimitive(value)
            }
            is Int -> {
                type = "int"
                JsonPrimitive(value)
            }
            is Long -> {
                type = "long"
                JsonPrimitive(value)
            }
            is Float -> {
                if (!value.isFinite()) return null
                type = "float"
                JsonPrimitive(value.toDouble())
            }
            is Set<*> -> {
                val strings = value.filterIsInstance<String>()
                if (strings.size != value.size || strings.size > MAX_SET_ITEMS || strings.any { it.length > 10_000 }) return null
                type = "stringSet"
                JsonArray(strings.sorted().map(::JsonPrimitive))
            }
            else -> return null
        }
        return buildJsonObject {
            put("type", JsonPrimitive(type))
            put("value", encoded)
        }
    }

    private fun decodeValue(wrapper: JsonObject): Any {
        val type = wrapper["type"]?.asString("type")
            ?: throw IOException("Тип значения резервной копии отсутствует.")
        val value = wrapper["value"] ?: throw IOException("Значение резервной копии отсутствует.")
        return when (type) {
            "string" -> value.asString("value").also {
                if (it.length > MAX_STRING_LENGTH) throw IOException("Строка в резервной копии слишком длинная.")
            }
            "boolean" -> value.asBoolean("value")
            "int" -> value.asInt("value")
            "long" -> value.asLong("value")
            "float" -> value.asFloat("value").also {
                if (!it.isFinite()) throw IOException("Число в резервной копии недопустимо.")
            }
            "stringSet" -> {
                val array = value as? JsonArray ?: throw IOException("Набор значений повреждён.")
                if (array.size > MAX_SET_ITEMS) throw IOException("Слишком много элементов в наборе.")
                buildSet {
                    array.forEach { element ->
                        val item = element.asString("set item")
                        if (item.length > 10_000) throw IOException("Элемент набора слишком длинный.")
                        add(item)
                    }
                }
            }
            else -> throw IOException("Тип значения резервной копии не поддерживается.")
        }
    }

    private fun JsonElement.asString(field: String): String {
        val primitive = this as? JsonPrimitive ?: throw IOException("Поле $field должно быть строкой.")
        if (!primitive.isString) throw IOException("Поле $field должно быть строкой.")
        return primitive.contentOrNull ?: throw IOException("Поле $field пустое.")
    }

    private fun JsonElement.asBoolean(field: String): Boolean =
        (this as? JsonPrimitive)?.booleanOrNull ?: throw IOException("Поле $field должно быть логическим.")

    private fun JsonElement.asInt(field: String): Int =
        (this as? JsonPrimitive)?.intOrNull ?: throw IOException("Поле $field должно быть целым.")

    private fun JsonElement.asLong(field: String): Long =
        (this as? JsonPrimitive)?.longOrNull ?: throw IOException("Поле $field должно быть целым.")

    private fun JsonElement.asFloat(field: String): Float =
        (this as? JsonPrimitive)?.floatOrNull ?: throw IOException("Поле $field должно быть числом.")
}
