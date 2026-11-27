package app.alfapos.owner

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.ui.OwnerApp
import app.alfapos.shared.owner.ui.OwnerScreen
import app.alfapos.shared.owner.ui.OwnerState
import app.alfapos.shared.owner.ui.OwnerTab
import app.alfapos.shared.store.MemoryStore
import com.github.takahirom.roborazzi.captureRoboImage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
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
class OwnerScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = MemoryStore()

    /** Hər sorğu: metod + yol (tətbiq yalnız oxuyur, giriş/çıxışdan başqa POST olmamalıdır). */
    private val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var expired = false
    @Volatile private var wrongPassword = false

    private val engine = MockEngine { request ->
        requests += request.method.value + " " + request.url.encodedPath
        when (request.url.encodedPath) {
            "/native/owner-login" -> if (wrongPassword) {
                respond("""{"message":"x","errors":{"email":["Email və ya parol yanlışdır."]}}""", HttpStatusCode.UnprocessableEntity, json)
            } else {
                respond("""{"user":{"id":3,"name":"Rəşad","role":"admin","scopes":[]},"shop":"Dükan"}""", HttpStatusCode.OK, json)
            }
            "/dashboard" -> if (expired) respond("{}", HttpStatusCode.Unauthorized, json) else respond(DASHBOARD, HttpStatusCode.OK, json)
            else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
        }
    }

    private fun newState() = OwnerState(OwnerAuth(store, OwnerAuth.client(engine), appVersion = "1.0.0"), appVersion = "1.0.0")

    private fun settle(condition: () -> Boolean) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeBy(50)
            condition()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun loggedIn(): OwnerState {
        val state = newState()
        compose.setContent { OwnerApp(state) }
        compose.onNodeWithTag("login_email").performTextInput("sahib@dukan.az")
        compose.onNodeWithTag("login_password").performTextInput("gizli123")
        compose.onNodeWithTag("login_submit").performClick()
        settle { state.screen == OwnerScreen.Main && state.today != null }
        return state
    }

    @Test
    fun owner_manifest_is_https_only() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:usesCleartextTraffic=\"false\""))
        val config = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(config.contains("cleartextTrafficPermitted=\"false\""))
        assertTrue(File("src/main/res/values/strings.xml").readText().contains("AlfaPOS Sahib"))
        assertTrue(File("src/main/res/values/colors.xml").readText().contains("#2563EB"))
    }

    @Test
    fun login_screen() {
        store.set("owner_email", "sahib@dukan.az")
        val state = newState()
        compose.setContent { OwnerApp(state) }
        assertEquals(OwnerScreen.Login, state.screen)
        compose.onNodeWithText("AlfaPOS Sahib").assertIsDisplayed()
        compose.onNodeWithText("sahib@dukan.az").assertIsDisplayed()
        compose.onNodeWithText("Daxil ol").assertIsDisplayed()
        shot("login")
    }

    @Test
    fun wrong_password_shows_server_message() {
        wrongPassword = true
        val state = newState()
        compose.setContent { OwnerApp(state) }
        compose.onNodeWithTag("login_email").performTextInput("sahib@dukan.az")
        compose.onNodeWithTag("login_password").performTextInput("səhv")
        compose.onNodeWithTag("login_submit").performClick()
        settle { state.error != null }
        assertEquals(OwnerScreen.Login, state.screen)
        compose.onNodeWithText("Email və ya parol yanlışdır.").assertIsDisplayed()
        shot("login_error")
    }

    @Test
    fun today_screen_shows_sales() {
        val state = loggedIn()
        assertEquals(OwnerTab.Today, state.tab)
        compose.onNodeWithText("Xoş gəldiniz, Rəşad 👋").assertIsDisplayed()
        compose.onNodeWithText("Bugünkü gəlir").assertIsDisplayed()
        compose.onNodeWithTag("kpi_revenue").assertIsDisplayed().assertTextEquals("1250.50 ₼")
        compose.onNodeWithText("Bugünkü sifarişlər").assertIsDisplayed()
        compose.onNodeWithTag("kpi_orders").assertTextEquals("42")
        listOf("Bu gün", "Hesabatlar", "Anbar", "Ləğvlər", "Fakturalar").forEach { compose.onNodeWithTag("tab_$it").assertIsDisplayed() }
        shot("today")
        compose.onNodeWithText("Top məhsullar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Plov").performScrollTo().assertIsDisplayed()
        shot("today_more")
        // Yalnız oxuyur: girişdən başqa yazı sorğusu yoxdur
        val writes = requests.filter { !it.startsWith("GET ") }
        assertEquals(listOf("POST /native/owner-login"), writes)
        // Son e-poçt yadda qalır, parol yox
        assertEquals("sahib@dukan.az", store.get("owner_email"))
    }

    @Test
    fun other_tabs_are_placeholders() {
        val state = loggedIn()
        compose.onNodeWithTag("tab_Anbar").performClick()
        compose.waitForIdle()
        assertEquals(OwnerTab.Stock, state.tab)
        compose.onNodeWithText("Bu bölmə tezliklə əlavə olunacaq.").assertIsDisplayed()
        shot("tab_placeholder")
    }

    @Test
    fun session_expired_returns_to_login() {
        val state = loggedIn()
        expired = true
        compose.onNodeWithTag("today_refresh").performClick()
        settle { state.screen == OwnerScreen.Login }
        compose.onNodeWithText("Sessiya bitib. Yenidən daxil olun.").assertIsDisplayed()
        // E-poçt yerində qalır, parol yenidən yazılır
        compose.onNodeWithText("sahib@dukan.az").assertIsDisplayed()
        shot("login_session_expired")
    }

    @Test
    fun logout_returns_to_login() {
        val state = loggedIn()
        compose.onNodeWithTag("today_logout").performClick()
        compose.onNodeWithText("Çıx").performClick()
        settle { state.screen == OwnerScreen.Login }
        assertTrue(requests.contains("POST /native/logout"))
        assertEquals(null, state.today)
    }

    companion object {
        val DASHBOARD = """
            {"view":"dashboard","data":{
              "revenueToday":"1250.50","revenueChange":12.5,"ordersToday":42,"ordersChange":-3.2,"activeOrders":5,
              "serviceToday":"60.00","taxToday":"0.00","goal":"2000.00",
              "trend":[{"label":"21.11","value":"800"},{"label":"22.11","value":"950"},{"label":"23.11","value":"700"},{"label":"24.11","value":"1100"},{"label":"25.11","value":"1300"},{"label":"26.11","value":"1000"},{"label":"27.11","value":"1250.5"}],
              "hourly":[{"hour":10,"total":"100","last_week":"80","checks":3},{"hour":11,"total":"220","last_week":"150","checks":6},{"hour":12,"total":"410","last_week":"300","checks":11},{"hour":13,"total":"320.5","last_week":"350","checks":9},{"hour":14,"total":"200","last_week":"120","checks":5}],
              "categorySales":[{"title":"İsti yeməklər","amount":"700","qty":"35"},{"title":"İçkilər","amount":"350.5","qty":"60"},{"title":"Desertlər","amount":"200","qty":"20"}],
              "returnStats":{"count":2,"amount":"18.00","refunds":"0.00","after_bill":1,"by_staff":[{"name":"Aysel","amount":"18.00","count":2}]},
              "tableSales":[{"title":"Masa 3","total":"320","checks":4},{"title":"Masa 1","total":"210","checks":3,"open_total":"45"}],
              "tableStats":{"used":6,"tables":12,"occupied":3,"checks":20,"total":"900"},"branchCount":1,
              "topItems":[{"title":"Plov","qty":"18"},{"title":"Çay","qty":"40.0000"}],
              "staffSales":[{"name":"Aysel","role":"Ofisiant","orders":12,"orders_total":"540","checks":0,"collected":"0"},{"name":"Kamran","role":"Kassir","orders":0,"orders_total":"0","checks":30,"collected":"1250.5"}],
              "branchSales":[],"terminalSales":[{"name":"Kassa 1","terminal_id":1,"total":"1250.5","checks":30}],
              "orderTypes":[{"type":"dinein","label":"Zalda","total":"1000","checks":25,"open":3},{"type":"takeaway","label":"Paket","total":"250.5","checks":5,"open":0}],
              "paymentMix":[{"title":"Nağd","icon":"cash","total":"800","checks":20,"change":5},{"title":"Kart","icon":"card","total":"450.5","checks":10}],
              "lowStock":[{"title":"Un","quantity":"2.5","unit":"kq"}],
              "reservations":[{"customer_name":"Elvin","people":4,"reserved_at":"2026-11-27T15:30:00.000000Z"}],
              "feedbacks":[{"name":"Nigar","rating":5,"comment":"Çox dadlı idi"}],"cancelledToday":1
            }}
        """.trimIndent()
    }
}
