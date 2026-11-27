package app.alfapos.shared.owner

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.defaultEngine
import app.alfapos.shared.store.KeyValueStore
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException

/** Daxil olmuş restoran sahibi (`native/owner-login` cavabı): ad, rol, icazələr və restoranın adı. */
data class Owner(val id: Long, val name: String, val role: String, val scopes: Set<String>, val shop: String)

/**
 * Sahibin e-poçt və parolla girişi. Server həmişə [SERVER]-dir; sessiya yalnız [api]-nin yaddaşdakı cookie-sidir
 * (tətbiq bağlananda yenidən daxil olmaq lazımdır). Yalnız son e-poçt saxlanır, parol heç vaxt.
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
        val user = result["user"]
        store.set(EMAIL_KEY, address)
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
        api.clearSession()
    }

    companion object {
        const val SERVER = "https://alfapos.app"
        private const val EMAIL_KEY = "owner_email"

        /** Sahib tətbiqinin klienti: həmişə bulud, X-AlfaPOS-Net başlığı olmadan. */
        fun client(engine: HttpClientEngine = defaultEngine()): ApiClient = ApiClient(SERVER, engine, sendsNetwork = false)
    }
}
