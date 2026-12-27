package app.chan24.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Event log (counterpart of iOS AppLog): recent network/parse/post errors.
 * Tokens, passcodes and post texts are never written. Nothing is logged in paranoia mode.
 */
object AppLog {
    data class Entry(val time: Long, val tag: String, val text: String)

    private const val KEY = "entries"
    private const val MAX_ENTRIES = 150
    private val mutable = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = mutable
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var settings: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val logPrefs = app.getSharedPreferences("app-log", Context.MODE_PRIVATE)
        val appSettings = app.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
        prefs = logPrefs
        settings = appSettings
        if (appSettings.getBoolean("paranoia", false) || appSettings.getBoolean("paranoia_cleanup_pending", false)) {
            mutable.value = emptyList()
            logPrefs.edit().putString(KEY, "[]").commit()
            return
        }
        mutable.value = runCatching {
            val array = JSONArray(logPrefs.getString(KEY, "[]") ?: "[]")
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                Entry(o.getLong("t"), o.getString("g"), o.getString("x"))
            }
        }.getOrDefault(emptyList())
    }

    fun add(tag: String, text: String) {
        val store = prefs ?: return
        if (settings?.getBoolean("paranoia", false) == true || settings?.getBoolean("paranoia_cleanup_pending", false) == true) return
        val clipped = text.take(500)
        synchronized(this) {
            val current = mutable.value
            val last = current.lastOrNull()
            if (last != null && last.tag == tag && last.text == clipped) return
            val next = (current + Entry(System.currentTimeMillis(), tag, clipped)).takeLast(MAX_ENTRIES)
            mutable.value = next
            persist(store, next)
        }
    }

    fun clear(): Boolean {
        val store = prefs ?: return false
        return synchronized(this) {
            mutable.value = emptyList()
            store.edit().putString(KEY, "[]").commit()
        }
    }

    private fun persist(store: SharedPreferences, list: List<Entry>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("t", it.time).put("g", it.tag).put("x", it.text)) }
        store.edit().putString(KEY, array.toString()).apply()
    }

    fun timeText(time: Long): String = SimpleDateFormat("dd.MM HH:mm:ss", Locale("ru", "RU")).format(Date(time))

    /** Text that is convenient to send to the developer. */
    fun report(versionLine: String): String = buildString {
        appendLine(versionLine)
        appendLine("Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}")
        appendLine()
        val list = mutable.value
        if (list.isEmpty()) appendLine("(журнал пуст)")
        list.forEach { appendLine("${timeText(it.time)} [${it.tag}] ${it.text}") }
    }
}
