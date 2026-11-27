package app.alfapos.shared.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectionTest {

    private val connection = Connection(
        server = "http://192.168.1.50:8090",
        deviceKey = "dev-key-123",
        shop = "Əsas filial",
        viaHub = true,
    )

    @Test
    fun saves_and_loads_connection() {
        val store = ConnectionStore(MemoryStore())

        store.save(connection)

        assertEquals(connection, store.load())
    }

    @Test
    fun clear_forgets_connection() {
        val store = ConnectionStore(MemoryStore())
        store.save(connection)

        store.clear()

        assertNull(store.load())
    }
}
