package app.alfapos.shared.waiter

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import kotlinx.coroutines.CancellationException

/** Daxil olmuş ofisiant: `scopes` — serverin bootstrap cavabındakı icazələr (ORDERS, POS, KITCHEN...); admin hər şeyi görür. */
data class Staff(val id: Long, val name: String, val scopes: Set<String>, val isAdmin: Boolean = false)

/**
 * Planşetin qoşulması (kodla) və işçinin PIN ilə girişi. Server cavabları kassanın Kassa.kt kodu ilə eynidir:
 * `native/pair` → {key, shop}, `native/login` → sessiya cookie-si, `native/bootstrap` → {user{scopes,...}}.
 */
class WaiterAuth(
    private val store: ConnectionStore,
    private val client: (String) -> ApiClient,
    private val appVersion: String = "1.0.0",
) {
    private var session: ApiClient? = null

    /** Daxil olmuş işçinin klienti (sifariş sorğuları üçün); çıxışdan sonra null. */
    val api: ApiClient? get() = session

    /** Son girişdəki `native/bootstrap` cavabı: menyu, kateqoriyalar, masalar. */
    var bootstrap: J = J.EMPTY
        private set

    suspend fun pair(server: String, code: String, deviceName: String): Connection {
        val address = normalizeServer(server) ?: throw ApiError(422, "Serverin ünvanını yazın (məs. 192.168.1.10).")
        val result = client(address).post(
            "native/pair",
            mapOf("code" to code.trim(), "name" to deviceName.ifBlank { "Ofisiant planşeti" }, "kind" to "waiter"),
        )
        val key = result["key"].str?.takeIf { it.isNotBlank() } ?: throw ApiError(0, "Serverin cavabı oxunmadı.")
        val connection = Connection(address, key, result["shop"].str.orEmpty(), address != CLOUD_URL)
        store.save(connection)
        return connection
    }

    suspend fun login(pin: String): Staff {
        val connection = store.load() ?: throw ApiError(0, "Planşet hələ qoşulmayıb.")
        val api = client(connection.server)
        session = api
        api.post("native/login", mapOf("key" to connection.deviceKey, "pin" to pin, "app_version" to appVersion))
        val data = api.get("native/bootstrap")
        val user = data["user"]
        val scopes = user["scopes"].items.mapNotNull { it.str }.toSet()
        if (!user["is_admin"].bool && "ORDERS" !in scopes && "POS" !in scopes) {
            closeSession(api)
            throw ApiError(403, "Bu tətbiq ofisiantlar üçündür: sifariş icazəniz yoxdur.")
        }
        bootstrap = data
        return Staff(user["id"].long, user["name"].str.orEmpty(), scopes, user["is_admin"].bool)
    }

    suspend fun logout() {
        val api = session ?: store.load()?.let { client(it.server) } ?: return
        closeSession(api)
    }

    private suspend fun closeSession(api: ApiClient) {
        try {
            api.post("native/logout")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Server əlçatmazdırsa da yerli sessiya bağlanır
        }
        api.clearSession()
        if (session === api) session = null
        bootstrap = J.EMPTY
    }

    companion object {
        const val CLOUD_URL = "https://alfapos.app"
        const val LAN_PORT = 8090

        /** `alfapos.app` → bulud; IP/host (sxemsiz) → `http://host:8090`; port və ya sxem yazılıbsa saxlanır. */
        fun normalizeServer(input: String): String? {
            val value = input.trim().trimEnd('/')
            if (value.isEmpty()) return null
            val host = value.substringAfter("://").substringBefore('/').lowercase()
            if (host == "alfapos.app" || host == "www.alfapos.app") return CLOUD_URL
            val withScheme = if (value.startsWith("http://") || value.startsWith("https://")) value else "http://$value"
            return if (withScheme.substringAfter("://").contains(':')) withScheme else "$withScheme:$LAN_PORT"
        }
    }
}
