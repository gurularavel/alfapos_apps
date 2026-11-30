package app.alfapos.shared.owner

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.net.defaultEngine
import app.alfapos.shared.store.KeyValueStore
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException

/** Daxil olmuş restoran sahibi (`native/owner-login` cavabı): ad, rol, icazələr və restoranın adı. */
data class Owner(val id: Long, val name: String, val role: String, val scopes: Set<String>, val shop: String) {
    /** Sahib (admin) hər şeyi görür; menecer yalnız icazəsi olan bölmələri (serverin scope qaydası ilə eyni). */
    fun allows(scopeList: String): Boolean = role == "admin" || scopeList.split(',').any { it.trim() in scopes }
}

/**
 * Sahibin e-poçt və parolla girişi. Server həmişə [SERVER]-dir. Sessiya [api]-nin cookie-sidir: klientin
 * `sessionStore`-u (telefonda şifrələnmiş saxlayıcı) varsa cookie-lər və sahibin adı orada qalır, tətbiq yenidən
 * açılanda [restore] girişi bərpa edir. Son e-poçt adi saxlayıcıdadır, parol heç vaxt saxlanmır.
 */
class OwnerAuth(
    private val store: KeyValueStore,
    val api: ApiClient,
    private val appVersion: String = "1.0.0",
) {
    fun savedEmail(): String? = store.get(EMAIL_KEY)?.takeIf { it.isNotBlank() }

    suspend fun login(email: String, password: String): Owner {
        val address = email.trim()
        if (address.isEmpty() || password.isEmpty()) throw ApiError(422, "Email və parolu yazın.")
        // Köhnə sessiyanın cookie-si yeni girişə qarışmasın
        api.clearSession()
        val result = api.post("native/owner-login", mapOf("email" to address, "password" to password, "app_version" to appVersion))
        store.set(EMAIL_KEY, address)
        api.sessionStore?.set(OWNER_KEY, J.stringify(mapOf("user" to result["user"], "shop" to result["shop"])))
        return owner(result)
    }

    /** Saxlanmış sessiya (cookie + sahibin adı) varsa onu qaytarır; server onu ilk sorğuda yoxlayır. */
    fun restore(): Owner? {
        val saved = api.sessionStore?.get(OWNER_KEY) ?: return null
        if (!api.hasSession) {
            forget()
            return null
        }
        return try { owner(J.parse(saved)).takeIf { it.id > 0 } } catch (e: Exception) { null } ?: run {
            forget()
            null
        }
    }

    /** Yerli sessiyanı silir (çıxış, vaxtı bitmiş sessiya). */
    fun forget() {
        api.clearSession()
        api.sessionStore?.set(OWNER_KEY, null)
    }

    private fun owner(result: J): Owner {
        val user = result["user"]
        return Owner(
            id = user["id"].long,
            name = user["name"].str.orEmpty(),
            role = user["role"].str.orEmpty(),
            scopes = user["scopes"].items.mapNotNull { it.str }.toSet(),
            shop = result["shop"].str.orEmpty(),
        )
    }

    suspend fun logout() {
        try {
            api.post("native/logout")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Server əlçatmazdırsa da yerli sessiya bağlanır
        }
        // Açıq çıxış: bitməmiş bazarlıq səbəti də silinir (sessiya bitəndə qalır)
        api.sessionStore?.set(DraftStore.KEY, null)
        forget()
    }

    companion object {
        const val SERVER = "https://alfapos.app"
        private const val EMAIL_KEY = "owner_email"
        private const val OWNER_KEY = "owner"

        /**
         * Sahib tətbiqinin klienti: həmişə bulud, X-AlfaPOS-Net başlığı olmadan.
         * [session] — sessiya cookie-lərinin saxlandığı yer (telefonda şifrələnmiş [app.alfapos.shared.store.SecureStore]).
         */
        fun client(engine: HttpClientEngine = defaultEngine(), session: KeyValueStore? = null): ApiClient =
            ApiClient(SERVER, engine, sendsNetwork = false, sessionStore = session)
    }
}
