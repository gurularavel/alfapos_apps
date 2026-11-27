package app.alfapos.waiter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.SessionExpired
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState
import com.github.takahirom.roborazzi.captureRoboImage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class WaiterScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = ConnectionStore(MemoryStore())
    private var offline = false

    private val engine = MockEngine { request ->
        if (offline) throw java.io.IOException("no route")
        when (request.url.encodedPath) {
            "/native/pair" -> respond("""{"key":"K1","shop":"Dükan"}""", HttpStatusCode.OK, json)
            "/native/bootstrap" -> respond(
                """{"user":{"id":7,"name":"Aysel","scopes":["ORDERS"],"is_admin":false}}""",
                HttpStatusCode.OK,
                json,
            )
            else -> respond("{}", HttpStatusCode.OK, json)
        }
    }

    private fun newState(): WaiterState =
        WaiterState(WaiterAuth(store, client = { server -> ApiClient(server, engine) }), store, deviceName = "Test telefonu")

    private fun pairedStore() = store.save(Connection("https://alfapos.app", "K1", "Dükan", false))

    private fun settle(condition: () -> Boolean) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeBy(50)
            condition()
        }
    }

    private fun shot(name: String) {
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun waiter_manifest_allows_cleartext() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
        val config = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(config.contains("cleartextTrafficPermitted=\"true\""))
    }

    @Test
    fun first_launch_shows_pair_screen() {
        val state = newState()
        compose.setContent { WaiterApp(state) }
        assertEquals(WaiterScreen.Pair, state.screen)
        compose.onNodeWithText("AlfaPOS Ofisiant").assertIsDisplayed()
        compose.onNodeWithText("alfapos.app (bulud)").assertIsDisplayed()
        compose.onNodeWithText("Windows kassa (şəbəkə)").assertIsDisplayed()
        shot("pair_cloud")
        compose.onNodeWithText("Windows kassa (şəbəkə)").performClick()
        compose.onNodeWithTag("pair_address").assertIsDisplayed()
        shot("pair_lan")
    }

    @Test
    fun pairing_with_code_moves_to_pin() {
        val state = newState()
        compose.setContent { WaiterApp(state) }
        compose.onNodeWithText("alfapos.app (bulud)").performClick()
        compose.onNodeWithTag("pair_code").performTextInput("123456")
        compose.onNodeWithText("Qoşul").performClick()
        settle { state.screen == WaiterScreen.Pin }
        assertEquals("https://alfapos.app", store.load()?.server)
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
    }

    @Test
    fun pairing_offline_shows_error_inline() {
        offline = true
        val state = newState()
        compose.setContent { WaiterApp(state) }
        compose.onNodeWithText("alfapos.app (bulud)").performClick()
        compose.onNodeWithTag("pair_code").performTextInput("123456")
        compose.onNodeWithText("Qoşul").performClick()
        settle { state.error != null }
        assertEquals(WaiterScreen.Pair, state.screen)
        compose.onNodeWithText(state.error!!).assertIsDisplayed()
        shot("pair_error")
    }

    @Test
    fun paired_device_shows_pin_screen() {
        pairedStore()
        val state = newState()
        compose.setContent { WaiterApp(state) }
        assertEquals(WaiterScreen.Pin, state.screen)
        compose.onNodeWithText("Dükan").assertIsDisplayed()
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
        shot("pin")
    }

    @Test
    fun correct_pin_opens_home() {
        pairedStore()
        val state = newState()
        compose.setContent { WaiterApp(state) }
        enterPin("1234")
        settle { state.screen is WaiterScreen.Home }
        compose.onNodeWithText("Salam, Aysel").assertIsDisplayed()
        shot("home")
    }

    @Test
    fun session_expired_returns_to_pin() {
        pairedStore()
        val state = newState()
        compose.setContent { WaiterApp(state) }
        enterPin("1234")
        settle { state.screen is WaiterScreen.Home }

        runBlocking { state.guarded { throw SessionExpired() } }
        compose.waitForIdle()

        assertEquals(WaiterScreen.Pin, state.screen)
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
        compose.onNodeWithText("Sessiya bitib. Yenidən PIN ilə daxil olun.").assertIsDisplayed()
        shot("pin_session_expired")
    }

    private fun enterPin(pin: String) {
        pin.forEach { compose.onNodeWithText(it.toString()).performClick() }
    }
}
