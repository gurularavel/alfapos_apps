package app.alfapos.shared.net

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiClientTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun sends_native_header_and_xsrf_from_cookie() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            seen += request
            if (seen.size == 1) {
                respond("{}", HttpStatusCode.OK, headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.SetCookie to listOf("XSRF-TOKEN=abc%3D; Path=/"),
                ))
            } else {
                respond("""{"ok":true}""", HttpStatusCode.OK, json)
            }
        }
        val api = ApiClient("https://x.test/", engine)
        api.get("native/ping")
        assertEquals(true, api.post("orders", mapOf("a" to 1))["ok"].bool)
        val post = seen[1]
        assertEquals("1", post.headers["X-AlfaPOS-Native"])
        assertEquals("abc=", post.headers["X-XSRF-TOKEN"])
        assertEquals("application/json", post.headers["Accept"])
    }

    @Test
    fun validation_error_becomes_ApiError_with_first_field_message() = runTest {
        val engine = MockEngine {
            respond("""{"message":"x","errors":{"pin":["PIN yanlışdır."]}}""", HttpStatusCode.UnprocessableEntity, json)
        }
        val error = assertFailsWith<ApiError> { ApiClient("https://x.test", engine).post("native/login") }
        assertEquals(422, error.status)
        assertEquals("PIN yanlışdır.", error.message)
        assertEquals("PIN yanlışdır.", error.fields["pin"])
    }

    @Test
    fun expired_session_raises_SessionExpired() = runTest {
        for (code in listOf(HttpStatusCode.Unauthorized, HttpStatusCode(419, "Page Expired"))) {
            val engine = MockEngine { respond("{}", code, json) }
            assertFailsWith<SessionExpired> { ApiClient("https://x.test", engine).get("orders") }
        }
    }

    @Test
    fun network_failure_raises_Offline() = runTest {
        val engine = MockEngine { throw Exception("connection refused") }
        assertFailsWith<Offline> { ApiClient("https://x.test", engine).get("orders") }
    }

    @Test
    fun cents_parse_like_the_kassa() {
        assertEquals(1250L, J.parse("""{"a":"12.50","b":12.5,"c":"0.005"}""")["a"].cents)
        assertEquals(1250L, J.parse("""{"b":12.5}""")["b"].cents)
        assertEquals(1L, J.parse("""{"c":"0.005"}""")["c"].cents)
    }

    @Test
    fun body_read_failure_on_success_raises_Offline() = runTest {
        val engine = MockEngine {
            respond(
                io.ktor.utils.io.ByteChannel().also { it.cancel(Exception("reset")) },
                HttpStatusCode.OK, json,
            )
        }
        assertFailsWith<Offline> { ApiClient("https://x.test", engine).get("orders") }
    }

    @Test
    fun non_finite_numbers_do_not_throw() {
        val j = J.parse("""{"a":"NaN","b":"Infinity"}""")
        assertEquals(0L, j["a"].cents)
        assertEquals(0L, j["b"].long)
        assertEquals(0.0, j["b"].double)
        assertEquals(null, Money.parse("NaN"))
    }
}
