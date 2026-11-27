package app.alfapos.shared.store

/**
 * Planşetin qoşulma ayarları: hansı serverə qoşulub, cihazın açarı, şöbə adı, hub üzərindən olub-olmaması.
 */
data class Connection(
    val server: String,
    val deviceKey: String,
    val shop: String,
    val viaHub: Boolean,
)

/** [Connection]-u ayrı açarlarla saxlayır. Server və ya açar yoxdursa `load()` null qaytarır. */
class ConnectionStore(private val store: KeyValueStore) {

    fun load(): Connection? {
        val server = store.get(KEY_SERVER)
        val deviceKey = store.get(KEY_DEVICE_KEY)
        if (server.isNullOrBlank() || deviceKey.isNullOrBlank()) return null
        return Connection(
            server = server,
            deviceKey = deviceKey,
            shop = store.get(KEY_SHOP).orEmpty(),
            viaHub = store.get(KEY_VIA_HUB) == "true",
        )
    }

    fun save(connection: Connection) {
        store.set(KEY_SERVER, connection.server)
        store.set(KEY_DEVICE_KEY, connection.deviceKey)
        store.set(KEY_SHOP, connection.shop)
        store.set(KEY_VIA_HUB, connection.viaHub.toString())
    }

    fun clear() {
        store.set(KEY_SERVER, null)
        store.set(KEY_DEVICE_KEY, null)
        store.set(KEY_SHOP, null)
        store.set(KEY_VIA_HUB, null)
    }

    private companion object {
        const val KEY_SERVER = "connection.server"
        const val KEY_DEVICE_KEY = "connection.key"
        const val KEY_SHOP = "connection.shop"
        const val KEY_VIA_HUB = "connection.viaHub"
    }
}
