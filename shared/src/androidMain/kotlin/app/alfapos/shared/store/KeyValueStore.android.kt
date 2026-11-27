package app.alfapos.shared.store

import android.content.Context

/**
 * Android üzərində [KeyValueStore]: adi SharedPreferences (kassa kimi).
 * Cihaz açarı tək dəyərdir, ayrıca şifrələmə (EncryptedSharedPreferences) istifadə olunmur.
 */
class PrefsStore(context: Context, name: String) : KeyValueStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun set(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }
}
