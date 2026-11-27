package app.alfapos.shared.store

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Şifrələnmiş [KeyValueStore]: EncryptedSharedPreferences, açar Android Keystore-dadır (sahib tətbiqinin sessiya
 * cookie-ləri). Keystore açarı itibsə (fayl köhnə açarla şifrələnib) fayl silinib yenidən yaradılır; yenə alınmırsa
 * heç nə saxlanmır (tətbiq hər açılışda girişi soruşur), açıq mətnlə heç vaxt yazılmır.
 */
class SecureStore(context: Context, private val name: String) : KeyValueStore {
    private val app = context.applicationContext
    private val prefs: SharedPreferences? = open() ?: run {
        app.deleteSharedPreferences(name)
        open()
    }

    private fun open(): SharedPreferences? = try {
        EncryptedSharedPreferences.create(
            name,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            app,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        null
    }

    override fun get(key: String): String? = try {
        prefs?.getString(key, null)
    } catch (e: Exception) {
        null
    }

    override fun set(key: String, value: String?) {
        try {
            prefs?.edit()?.apply { if (value == null) remove(key) else putString(key, value) }?.apply()
        } catch (e: Exception) {
            // Şifrələmə alınmadısa sessiya sadəcə saxlanmır
        }
    }
}
