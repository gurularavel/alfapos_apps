package app.alfapos.shared.owner

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.store.MemoryStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnerAuthTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val seen = mutableListOf<HttpRequestData>()
    private val store = MemoryStore()

    private fun auth(handler: (HttpRequestData) -> Pair<HttpStatusCode, String>): OwnerAuth {
        val engine = MockEngine { request ->
            seen += request
            val (status, body) = handler(request)
            respond(body, status, json)
        }
        return OwnerAuth(store, OwnerAuth.client(engine), appVersion = "1.0.0")
    }

    private val ok: (HttpRequestData) -> Pair<HttpStatusCode, String> = {
        HttpStatusCode.OK to """{"user":{"id":3,"name":"Rəşad","role":"admin","scopes":["DASHBOARD","REPORTS"]},"shop":"Dükan"}"""
    }

    @Test
    fun login_posts_email_and_password() = runTest {
        val owner = auth(ok).login(" sahib@dukan.az ", "gizli123")

        val request = seen.single()
        assertEquals("https://alfapos.app/native/owner-login", request.url.toString())
        assertEquals("POST", request.method.value)
        val body = (request.body as TextContent).text
        assertTrue(body.contains("\"email\":\"sahib@dukan.az\""), body)
        assertTrue(body.contains("\"password\":\"gizli123\""), body)
        assertTrue(body.contains("\"app_version\":\"1.0.0\""), body)
        assertEquals(Owner(3, "Rəşad", "admin", setOf("DASHBOARD", "REPORTS"), "Dükan"), owner)
    }

    @Test
    fun login_remembers_email_but_not_password() = runTest {
        auth(ok).login("sahib@dukan.az", "gizli123")
        assertEquals("sahib@dukan.az", OwnerAuth(store, OwnerAuth.client(MockEngine { respond("{}") })).savedEmail())
        assertNull(store.get("password"))
        assertNull(store.get("owner_password"))
    }

    @Test
    fun owner_client_never_sends_network_header() = runTest {
        ApiClient.network = "wifi"
        try {
            auth(ok).login("sahib@dukan.az", "gizli123")
        } finally {
            ApiClient.network = null
        }
        assertNull(seen.single().headers["X-AlfaPOS-Net"])
    }

    @Test
    fun wrong_password_shows_server_message() = runTest {
        val a = auth { HttpStatusCode.UnprocessableEntity to """{"message":"x","errors":{"email":["Email və ya parol yanlışdır."]}}""" }
        val error = assertFailsWith<ApiError> { a.login("sahib@dukan.az", "səhv") }
        assertEquals("Email və ya parol yanlışdır.", error.message)
        assertNull(a.savedEmail())
    }

    @Test
    fun too_many_attempts_shows_server_message() = runTest {
        val message = "Çox giriş cəhdi. 42 saniyə sonra yenidən yoxlayın."
        val a = auth { HttpStatusCode.TooManyRequests to """{"message":"$message"}""" }
        val error = assertFailsWith<ApiError> { a.login("sahib@dukan.az", "x") }
        assertEquals(message, error.message)
    }

    @Test
    fun empty_fields_are_refused_without_request() = runTest {
        val a = auth(ok)
        assertEquals("Email və parolu yazın.", assertFailsWith<ApiError> { a.login(" ", "x") }.message)
        assertEquals("Email və parolu yazın.", assertFailsWith<ApiError> { a.login("a@b.az", "") }.message)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun logout_calls_server_and_keeps_email() = runTest {
        val a = auth(ok)
        a.login("sahib@dukan.az", "gizli123")
        a.logout()
        assertEquals("/native/logout", seen.last().url.encodedPath)
        assertEquals("sahib@dukan.az", a.savedEmail())
    }

    @Test
    fun logout_offline_still_ends_session() = runTest {
        var fail = false
        val engine = MockEngine { request ->
            seen += request
            if (fail) throw RuntimeException("no route")
            respond(ok(request).second, HttpStatusCode.OK, json)
        }
        val a = OwnerAuth(store, OwnerAuth.client(engine))
        a.login("sahib@dukan.az", "gizli123")
        fail = true
        a.logout()
        assertEquals("sahib@dukan.az", a.savedEmail())
    }
}
