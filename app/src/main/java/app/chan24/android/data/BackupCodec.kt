package app.chan24.android.data

import org.json.JSONArray
import org.json.JSONObject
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
        "media-library-settings"
    )

    fun isAllowedKey(key: String): Boolean {
        if (key.isBlank() || key.length > MAX_KEY_LENGTH) return false
        val normalized = key.lowercase()
        val forbidden = listOf(
            "password", "passcode", "cookie", "token", "session", "secret",
            "credential", "authorization", "passloggedin", "postsubmissionuncertain", "appLog", "offlineArchive",
            "offlineDownloadRecovery", "savedMediaEntries", "composeDraftLibrary"
        )
        if (normalized == "host" || forbidden.any { normalized.contains(it.lowercase()) }) return false
        return !normalized.startsWith("draft") &&
            !normalized.startsWith("fourchandraft") &&
            !normalized.startsWith("postsubmissionuncertain")
    }

    fun encode(source: Map<String, Map<String, Any>>, createdAt: Long = System.currentTimeMillis()): ByteArray {
        val root = JSONObject()
            .put("app", "24chan")
            .put("format", FORMAT_VERSION)
            .put("createdAt", createdAt)
        val storesObject = JSONObject()
        var count = 0
        source.toSortedMap().forEach storeLoop@ { (storeName, values) ->
            if (storeName !in allowedStores) return@storeLoop
            val storeObject = JSONObject()
            values.toSortedMap().forEach valueLoop@ { (key, value) ->
                if (!isAllowedKey(key)) return@valueLoop
                val encoded = encodeValue(value) ?: return@valueLoop
                storeObject.put(key, encoded)
                count++
                if (count > MAX_VALUES) throw IOException("Слишком много значений в резервной копии.")
            }
            storesObject.put(storeName, storeObject)
        }
        if (storesObject.length() > MAX_STORES) throw IOException("Слишком много разделов в резервной копии.")
        root.put("stores", storesObject)
        val bytes = root.toString().toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_BYTES) throw IOException("Резервная копия превышает 10 МБ.")
        return bytes
    }

    fun decode(bytes: ByteArray): BackupPayload {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw IOException("Размер резервной копии недопустим.")
        val root = try {
            JSONObject(String(bytes, StandardCharsets.UTF_8))
        } catch (error: Exception) {
            throw IOException("Файл резервной копии повреждён.", error)
        }
        if (root.optString("app") != "24chan" || root.optInt("format", -1) != FORMAT_VERSION) {
            throw IOException("Формат резервной копии не поддерживается.")
        }
        val storesObject = root.optJSONObject("stores")
            ?: throw IOException("В резервной копии отсутствуют данные.")
        if (storesObject.length() > MAX_STORES) throw IOException("Слишком много разделов в резервной копии.")
        var count = 0
        val stores = linkedMapOf<String, Map<String, Any>>()
        val names = storesObject.keys()
        while (names.hasNext()) {
            val storeName = names.next()
            if (storeName !in allowedStores) throw IOException("В резервной копии найден неизвестный раздел.")
            val objectForStore = storesObject.optJSONObject(storeName)
                ?: throw IOException("Раздел резервной копии повреждён.")
            val values = linkedMapOf<String, Any>()
            val keys = objectForStore.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!isAllowedKey(key)) throw IOException("Резервная копия содержит запрещённый ключ.")
                val wrapper = objectForStore.optJSONObject(key)
                    ?: throw IOException("Значение резервной копии повреждено.")
                val value = decodeValue(wrapper)
                values[key] = value
                count++
                if (count > MAX_VALUES) throw IOException("Слишком много значений в резервной копии.")
            }
            stores[storeName] = values
        }
        return BackupPayload(root.optLong("createdAt", 0L), stores)
    }

    private fun encodeValue(value: Any): JSONObject? = when (value) {
        is String -> if (value.length <= MAX_STRING_LENGTH) JSONObject().put("type", "string").put("value", value) else null
        is Boolean -> JSONObject().put("type", "boolean").put("value", value)
        is Int -> JSONObject().put("type", "int").put("value", value)
        is Long -> JSONObject().put("type", "long").put("value", value)
        is Float -> if (value.isFinite()) JSONObject().put("type", "float").put("value", value.toDouble()) else null
        is Set<*> -> {
            val strings = value.filterIsInstance<String>()
            if (strings.size != value.size || strings.size > MAX_SET_ITEMS || strings.any { it.length > 10_000 }) null
            else JSONObject().put("type", "stringSet").put("value", JSONArray(strings.sorted()))
        }
        else -> null
    }

    private fun decodeValue(wrapper: JSONObject): Any = when (wrapper.optString("type")) {
        "string" -> wrapper.getString("value").also {
            if (it.length > MAX_STRING_LENGTH) throw IOException("Строка в резервной копии слишком длинная.")
        }
        "boolean" -> wrapper.getBoolean("value")
        "int" -> wrapper.getInt("value")
        "long" -> wrapper.getLong("value")
        "float" -> wrapper.getDouble("value").toFloat().also {
            if (!it.isFinite()) throw IOException("Число в резервной копии недопустимо.")
        }
        "stringSet" -> {
            val array = wrapper.optJSONArray("value") ?: throw IOException("Набор значений повреждён.")
            if (array.length() > MAX_SET_ITEMS) throw IOException("Слишком много элементов в наборе.")
            buildSet {
                for (index in 0 until array.length()) {
                    val raw = array.get(index)
                    if (raw !is String) throw IOException("Набор значений содержит неверный тип.")
                    val item = raw
                    if (item.length > 10_000) throw IOException("Элемент набора слишком длинный.")
                    add(item)
                }
            }
        }
        else -> throw IOException("Тип значения резервной копии не поддерживается.")
    }
}
