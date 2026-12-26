package app.chan24.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class BackupRestoreResult(
    val restoredValues: Int,
    val createdAt: Long,
    val restoredStores: Set<String>
)

object BackupManager {
    suspend fun export(context: Context): ByteArray = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val snapshot = BackupCodec.allowedStores.associateWith { name ->
            appContext.getSharedPreferences(name, Context.MODE_PRIVATE).all
                .filterKeys(BackupCodec::isAllowedKey)
                .mapValues { (_, value) -> value ?: "" }
        }
        BackupCodec.encode(snapshot)
    }

    suspend fun restore(context: Context, bytes: ByteArray): BackupRestoreResult = withContext(Dispatchers.IO) {
        val payload = BackupCodec.decode(bytes)
        if (payload.stores.isEmpty()) throw IOException("В резервной копии нет данных для восстановления.")
        val appContext = context.applicationContext
        val snapshots = payload.stores.keys.associateWith { name ->
            appContext.getSharedPreferences(name, Context.MODE_PRIVATE).all.toMap()
        }
        val touched = mutableListOf<String>()
        try {
            payload.stores.forEach { (name, values) ->
                val preferences = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                touched += name
                val editor = preferences.edit()
                values.forEach { (key, value) ->
                    if (!BackupCodec.isAllowedKey(key)) throw IOException("Запрещённый ключ в резервной копии.")
                    putValue(editor, key, value)
                }
                if (!editor.commit()) throw IOException("Не удалось записать раздел «$name».")
            }
        } catch (error: Exception) {
            touched.asReversed().forEach { name ->
                val preferences = appContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                val rollback = preferences.edit().clear()
                snapshots[name].orEmpty().forEach { (key, value) ->
                    if (value != null) putValue(rollback, key, value)
                }
                rollback.commit()
            }
            throw if (error is IOException) error else IOException(
                "Не удалось восстановить резервную копию. Изменения отменены.", error
            )
        }
        BackupRestoreResult(payload.valueCount, payload.createdAt, payload.stores.keys)
    }

    private fun putValue(editor: SharedPreferences.Editor, key: String, value: Any) {
        when (value) {
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            else -> throw IOException("Неподдерживаемый тип значения резервной копии.")
        }
    }
}
