package app.alfapos.shared.waiter

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WaiterAuthTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Harness(val engine: MockEngine, val store: ConnectionStore, val auth: WaiterAuth, val urls: MutableList<String>)

    private fun harness(handler: (HttpRequestData) -> Pair<HttpStatusCode, String>): Harness {
        val seen = mutableListOf<HttpRequestData>()
        val urls = mutableListOf<String>()
        val engine = MockEngine { request ->
            seen += request
            val (status, body) = handler(request)
            respond(body, status, json)
        }
        val store = ConnectionStore(MemoryStore())
        val auth = WaiterAuth(store, { server -> urls += server; ApiClient(server, engine) })
        return Harness(engine, store, auth, urls)
    }

    @Test
    fun pair_saves_connection_with_hub_flag() = runTest {
        var body = ""
        val h = harness { request ->
            assertEquals("http://192.168.1.5:8090/native/pair", request.url.toString())
            body = (request.body as io.ktor.http.content.TextContent).text
            HttpStatusCode.OK to """{"key":"K1","shop":"Dükan"}"""
        }
        val connection = h.auth.pair("192.168.1.5", "123456", "Planşet 1")
        assertEquals(Connection("http://192.168.1.5:8090", "K1", "Dükan", true), connection)
        assertEquals(connection, h.store.load())
        assertTrue(body.contains("\"kind\":\"waiter\""))
        assertTrue(body.contains("\"code\":\"123456\""))
    }

    @Test
    fun pair_cloud_uses_alfapos_app_without_hub() = runTest {
        val h = harness { HttpStatusCode.OK to """{"key":"K2","shop":"Bulud"}""" }
        val connection = h.auth.pair("alfapos.app", "123456", "P")
        assertEquals("https://alfapos.app", connection.server)
        assertEquals(false, connection.viaHub)
    }

    @Test
    fun pair_keeps_given_port() = runTest {
        val h = harness { HttpStatusCode.OK to """{"key":"K","shop":"S"}""" }
        assertEquals("http://10.0.0.2:9000", h.auth.pair("10.0.0.2:9000", "123456", "P").server)
    }

    @Test
    fun pair_shows_server_validation_message() = runTest {
        val message = "Bu restoranda Windows kassa var: planşeti ona şəbəkədən qoşun."
        val h = harness { HttpStatusCode.UnprocessableEntity to """{"message":"x","errors":{"code":["$message"]}}""" }
        val error = assertFailsWith<ApiError> { h.auth.pair("alfapos.app", "123456", "P") }
        assertEquals(message, error.message)
        assertEquals(null, h.store.load())
    }

    private fun connected(h: Harness) = h.store.save(Connection("https://alfapos.app", "K1", "Dükan", false))

    private fun routes(scopes: String, isAdmin: Boolean = false, log: MutableList<String> = mutableListOf()): (HttpRequestData) -> Pair<HttpStatusCode, String> = { request ->
        log += request.url.encodedPath
        when (request.url.encodedPath) {
            "/native/login" -> HttpStatusCode.OK to """{"user":{"id":7,"name":"Aygün"},"csrf":"t"}"""
            "/native/bootstrap" -> HttpStatusCode.OK to """{"user":{"id":7,"name":"Aygün","is_admin":$isAdmin,"scopes":$scopes}}"""
            else -> HttpStatusCode.OK to """{"ok":true}"""
        }
    }

    @Test
    fun login_returns_staff_with_scopes() = runTest {
        val h = harness(routes("""["ORDERS","POS"]"""))
        connected(h)
        val staff = h.auth.login("1234")
        assertEquals(Staff(7, "Aygün", setOf("ORDERS", "POS")), staff)
    }

    @Test
    fun login_sends_key_pin_and_version() = runTest {
        var loginBody = ""
        val h = harness { request ->
            if (request.url.encodedPath == "/native/login") loginBody = (request.body as io.ktor.http.content.TextContent).text
            routes("""["ORDERS"]""")(request)
        }
        connected(h)
        h.auth.login("1234")
        assertTrue(loginBody.contains("\"key\":\"K1\""))
        assertTrue(loginBody.contains("\"pin\":\"1234\""))
        assertTrue(loginBody.contains("\"app_version\":\"1.0.0\""))
    }

    @Test
    fun login_refuses_user_without_order_scope() = runTest {
        val log = mutableListOf<String>()
        val h = harness(routes("""["KITCHEN"]""", log = log))
        connected(h)
        val error = assertFailsWith<ApiError> { h.auth.login("1234") }
        assertEquals("Bu tətbiq ofisiantlar üçündür: sifariş icazəniz yoxdur.", error.message)
        assertTrue("/native/logout" in log)
    }

    @Test
    fun login_without_connection_fails() = runTest {
        val h = harness(routes("""["ORDERS"]"""))
        assertFailsWith<ApiError> { h.auth.login("1234") }
    }

    @Test
    fun logout_calls_server_and_keeps_connection() = runTest {
        val log = mutableListOf<String>()
        val h = harness(routes("""["ORDERS"]""", log = log))
        connected(h)
        h.auth.login("1234")
        h.auth.logout()
        assertEquals("/native/logout", log.last())
        assertNotNull(h.store.load())
    }
}
