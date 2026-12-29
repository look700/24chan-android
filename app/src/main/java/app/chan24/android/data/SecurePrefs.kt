package app.chan24.android.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Drop-in replacement for Context.getSharedPreferences: user data (history, bookmarks, drafts, cookies, ...)
 * is stored encrypted with a Keystore-backed key. Plain files are migrated on first open and then removed.
 * If the Keystore is unusable on a device the app falls back to the plain file instead of losing data or crashing.
 * Pure settings files (see [PLAIN]) stay plain: they are read constantly and hold nothing personal.
 */
object SecurePrefs {
    private val PLAIN = setOf("app-settings", "app-navigation", "media-library-settings")
    private val cache = HashMap<String, SharedPreferences>()

    fun open(context: Context, name: String): SharedPreferences {
        val app = context.applicationContext
        if (name in PLAIN) return app.getSharedPreferences(name, Context.MODE_PRIVATE)
        synchronized(cache) {
            cache[name]?.let { return it }
            val prefs = runCatching { createEncrypted(app, name) }.getOrNull()
                ?: app.getSharedPreferences(name, Context.MODE_PRIVATE)
            cache[name] = prefs
            return prefs
        }
    }

    private fun createEncrypted(app: Context, name: String): SharedPreferences {
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val encrypted = EncryptedSharedPreferences.create(
            app, "$name.enc", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val plain = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val old = plain.all
        if (old.isNotEmpty()) {
            val editor = encrypted.edit()
            for ((k, v) in old) when (v) {
                is Boolean -> editor.putBoolean(k, v)
                is Int -> editor.putInt(k, v)
                is Long -> editor.putLong(k, v)
                is Float -> editor.putFloat(k, v)
                is String -> editor.putString(k, v)
                is Set<*> -> editor.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
            // Remove the plain copy only after the encrypted write succeeded.
            if (editor.commit() && encrypted.all.size >= old.size) {
                plain.edit().clear().commit()
                app.deleteSharedPreferences(name)
            }
        }
        return encrypted
    }
}
