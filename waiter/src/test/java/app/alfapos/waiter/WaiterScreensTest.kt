package app.alfapos.waiter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.alfapos.shared.clockOverride
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.J
import app.alfapos.shared.net.SessionExpired
import app.alfapos.shared.print.DocPrinter
import app.alfapos.shared.print.PrintDoc
import app.alfapos.shared.print.PrintFailed
import app.alfapos.shared.print.PrinterAddresses
import app.alfapos.shared.print.PrinterNetwork
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.update.AppUpdates
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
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

    private val zone: java.util.TimeZone = java.util.TimeZone.getDefault()

    @Before
    fun fixClock() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        clockOverride = { now }
    }

    /** Testin saatı: avtomatik kilid testində irəli çəkilir. */
    @Volatile private var now = NOW

    @After
    fun releaseClock() {
        clockOverride = null
        java.util.TimeZone.setDefault(zone)
    }

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = ConnectionStore(MemoryStore())
    @Volatile private var offline = false
    @Volatile private var sendGate: CompletableDeferred<Unit>? = null
    private val sent = java.util.Collections.synchronizedList(mutableListOf<J>())
    private val posts = java.util.Collections.synchronizedList(mutableListOf<Pair<String, J>>())
    @Volatile private var bootstrap = BOOTSTRAP
    @Volatile private var callsJson = """{"calls":[]}"""
    @Volatile private var sendJson = """{"message":"Sifariş mətbəxə göndərildi.","order":{"id":43,"token_no":9}}"""
    private val printerStore = MemoryStore()
    private val printer = FakePrinter()
    private val network = FakeNetwork()

    /** Telefonun şəbəkəsi: 192.168.1.23/24, 9100 portu yalnız [open] ünvanlarda açıqdır. */
    private class FakeNetwork : PrinterNetwork {
        @Volatile var open = setOf("192.168.1.87")
        override fun localAddress() = "192.168.1.23" to 24
        override suspend fun isOpen(host: String, port: Int) = host in open
    }

    /** Printerin yerinə: nəyin hara çap olunduğunu yazır, istəsək xəta atır. */
    private class FakePrinter : DocPrinter {
        @Volatile var fail: String? = null
        val printed = java.util.Collections.synchronizedList(mutableListOf<Pair<String, PrintDoc>>())

        override suspend fun print(address: String, doc: PrintDoc) {
            fail?.let { throw PrintFailed(it) }
            printed += address to doc
        }
    }

    /** Hər sorğunun yolu (fon yoxlamalarını saymaq üçün). */
    private val requested = java.util.Collections.synchronizedList(mutableListOf<String>())

    private val engine = MockEngine { request ->
        requested += request.url.encodedPath
        if (offline) throw java.io.IOException("no route")
        when (request.url.encodedPath) {
            "/native/pair" -> respond("""{"key":"K1","shop":"Dükan"}""", HttpStatusCode.OK, json)
            "/native/bootstrap" -> respond(bootstrap, HttpStatusCode.OK, json)
            "/dashboard/orders/board" -> respond(if (sent.isEmpty()) BOARD else BOARD_AFTER_SEND, HttpStatusCode.OK, json)
            "/dashboard/pos/orders" -> {
                sendGate?.await()
                sent += J.parse((request.body as TextContent).text)
                respond(sendJson, HttpStatusCode.OK, json)
            }
            "/dashboard/waiter-calls" -> respond(callsJson, HttpStatusCode.OK, json)
            "/native/orders/43/kitchen" -> respond(KITCHEN, HttpStatusCode.OK, json)
            "/dashboard/reservations" -> if (request.method.value == "GET") respond(RESERVATIONS, HttpStatusCode.OK, json) else {
                posts += request.url.encodedPath to J.parse((request.body as TextContent).text)
                respond("""{"ok":true,"message":"Rezerv əlavə edildi."}""", HttpStatusCode.OK, json)
            }
            else -> {
                (request.body as? TextContent)?.let { posts += request.url.encodedPath to J.parse(it.text) }
                respond("""{"message":"Köçürüldü."}""", HttpStatusCode.OK, json)
            }
        }
    }

    private fun newState(): WaiterState =
        WaiterState(
            WaiterAuth(store, client = { server -> ApiClient(server, engine) }), store, deviceName = "Test telefonu",
            printers = PrinterAddresses(printerStore), printer = printer, network = network,
        )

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

    /** Pəncərə (dialoq) ayrıca kökdür: bütün ekran çəkilir. */
    private fun screenShot(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/$name.png")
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
    fun correct_pin_opens_tables() {
        loggedIn()
        compose.onNodeWithText("Masalar").assertIsDisplayed()
        compose.onNodeWithText("Aysel · Dükan").assertIsDisplayed()
    }

    @Test
    fun tables_screen_shows_busy_tables() {
        loggedIn()
        compose.onNodeWithTag("table_3").assertIsDisplayed()
        compose.onNodeWithText("Masa 3").assertIsDisplayed()
        compose.onNodeWithText("18.50 ₼").assertIsDisplayed()
        compose.onNodeWithText("Masa 1").assertIsDisplayed()
        compose.onNodeWithTag("table_1").assertIsDisplayed()
        shot("tables")
    }

    @Test
    fun order_screen_shows_lines_and_total() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 3").performClick()
        settle { state.detail != null }
        compose.onNodeWithText("Plov").assertIsDisplayed()
        compose.onNodeWithText("Çay").assertIsDisplayed()
        compose.onNodeWithText("* Acı olmasın").assertIsDisplayed()
        compose.onNodeWithTag("order_total").assertTextEquals("18.50 ₼")
        compose.onNodeWithTag("send").assertIsNotEnabled()
        shot("order")
    }

    @Test
    fun menu_adds_items_and_send_goes_to_kitchen() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 1").performClick()
        compose.onNodeWithText("Menyu").performClick()
        settle { state.screen is WaiterScreen.Menu }
        compose.onNodeWithTag("add_11").performClick()
        compose.onNodeWithTag("add_11").performClick()
        compose.onNodeWithTag("add_12").performClick()
        compose.onNodeWithText("Səbət · 3").assertIsDisplayed()
        shot("menu")
        compose.onNodeWithText("Səbət · 3").performClick()
        settle { state.screen is WaiterScreen.Order }
        compose.onNodeWithTag("cart_total").assertTextEquals("22.50 ₼")
        shot("order_cart")

        sendGate = CompletableDeferred()
        compose.onNodeWithTag("send").assertIsEnabled().performClick()
        settle { state.sending }
        compose.onNodeWithTag("send").assertIsNotEnabled()
        compose.onNodeWithText("Göndərilir...").assertIsDisplayed()
        sendGate!!.complete(Unit)
        settle { state.screen == WaiterScreen.Tables && state.tables.any { it.id == 1L && it.orderId != null } }

        assertEquals(1, sent.size)
        assertEquals(1L, sent[0]["store_table_id"].long)
        assertEquals(listOf(11L to 2L, 12L to 1L), sent[0]["cart"].items.map { it["menu_item_id"].long to it["quantity"].long })
        compose.onNodeWithText("Masa 1: sifariş mətbəxə getdi").assertIsDisplayed()
        shot("tables_after_send")
    }

    @Test
    fun menu_picker_adds_variant_and_addons() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 1").performClick()
        compose.onNodeWithText("Menyu").performClick()
        settle { state.screen is WaiterScreen.Menu }
        compose.onNodeWithTag("add_20").performClick()
        settle { state.picker != null }
        compose.onNodeWithTag("picker").assertIsDisplayed()
        compose.onNodeWithText("Böyük · 16.00 ₼").performClick()
        compose.onNodeWithTag("addon_301").performClick()
        compose.onNodeWithText("Əlavə et · 17.00 ₼").assertIsDisplayed()
        shot("menu_picker")
        compose.onNodeWithTag("picker_add").performClick()
        settle { state.picker == null }
        compose.onNodeWithText("Səbət · 1").performClick()
        settle { state.screen is WaiterScreen.Order }
        compose.onNodeWithText("Böyük, + Sous").assertIsDisplayed()
        compose.onNodeWithTag("cart_total").assertTextEquals("17.00 ₼")
        shot("order_cart_options")

        compose.onNodeWithTag("send").performClick()
        settle { sent.isNotEmpty() && state.screen == WaiterScreen.Tables }
        val line = sent[0]["cart"][0]
        assertEquals(20L, line["menu_item_id"].long)
        assertEquals(202L, line["variant_id"].long)
        assertEquals(listOf(301L), line["addon_ids"].items.map { it.long })
        assertEquals(false, line["is_half"].bool)
    }

    @Test
    fun menu_lunch_picker_adds_business_lunch() {
        bootstrap = BOOTSTRAP_LUNCH
        val state = loggedIn()
        compose.onNodeWithText("Masa 1").performClick()
        compose.onNodeWithText("Menyu").performClick()
        settle { state.screen is WaiterScreen.Menu }
        // Saat 12:00: günün naharı satışdadır, axşam dəsti (16:00-dan) görünmür
        compose.onNodeWithTag("lunch_5").assertIsDisplayed()
        compose.onNodeWithTag("lunch_6").assertDoesNotExist()
        shot("menu_lunches")
        compose.onNodeWithTag("lunch_5").performClick()
        settle { state.lunchPicker != null }
        compose.onNodeWithTag("lunch_picker").assertIsDisplayed()
        compose.onNodeWithTag("dish_16").performClick()
        compose.onNodeWithText("Əlavə et · 12.00 ₼").assertIsDisplayed()
        shot("menu_lunch_picker")
        compose.onNodeWithTag("lunch_add").performClick()
        settle { state.lunchPicker == null }
        // Kateqoriya seçiləndə lunch bölməsi gizlənir (kassa kimi)
        compose.onNodeWithText("İsti yeməklər").performClick()
        compose.onNodeWithTag("lunch_5").assertDoesNotExist()
        compose.onNodeWithText("Səbət · 1").performClick()
        settle { state.screen is WaiterScreen.Order }
        compose.onNodeWithText("Günün naharı").assertIsDisplayed()
        compose.onNodeWithText("Plov, Çay").assertIsDisplayed()
        compose.onNodeWithTag("cart_total").assertTextEquals("12.00 ₼")
        shot("order_cart_lunch")

        compose.onNodeWithTag("send").performClick()
        settle { sent.isNotEmpty() && state.screen == WaiterScreen.Tables }
        val line = sent[0]["cart"][0]
        assertTrue(line["menu_item_id"].isNull)
        assertEquals(5L, line["business_lunch_id"].long)
        assertEquals(listOf(16L), line["excluded_item_ids"].items.map { it.long })
        assertEquals(1L, line["quantity"].long)
    }

    @Test
    fun send_offline_keeps_cart_and_shows_error() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 1").performClick()
        compose.onNodeWithText("Menyu").performClick()
        compose.onNodeWithTag("add_11").performClick()
        compose.onNodeWithText("Səbət · 1").performClick()
        offline = true
        compose.onNodeWithTag("send").performClick()
        settle { state.error != null && !state.sending }
        assertTrue(state.screen is WaiterScreen.Order)
        assertEquals(1, state.cart.lines.size)
        compose.onNodeWithText(state.error!!).assertIsDisplayed()
        compose.onNodeWithTag("send").assertIsEnabled()
        shot("order_offline")
    }

    @Test
    fun session_expired_returns_to_pin() {
        val state = loggedIn()

        runBlocking { state.guarded { throw SessionExpired() } }
        compose.waitForIdle()

        assertEquals(WaiterScreen.Pin, state.screen)
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
        compose.onNodeWithText("Sessiya bitib. Yenidən PIN ilə daxil olun.").assertIsDisplayed()
        shot("pin_session_expired")
    }

    private class FakeUpdates(override val version: String = "1.0.3") : AppUpdates {
        override var checking by mutableStateOf(false)
        var calls = 0

        override fun checkNow() {
            calls++
        }
    }

    @Test
    fun tables_menu_offers_update_check_with_version() {
        val state = loggedIn()
        val updates = FakeUpdates()
        state.updates = updates
        compose.onNodeWithContentDescription("Daha çox").performClick()
        compose.onNodeWithText("Yeniləməni yoxla").assertIsDisplayed()
        compose.onNodeWithText("Versiya 1.0.3").assertIsDisplayed()
        screenShot("tables_menu_update")
        compose.onNodeWithTag("menu_update").performClick()
        assertEquals(1, updates.calls)
        // Yoxlama gedəndə menyuda "Yoxlanılır..." görünür və basmaq olmur
        updates.checking = true
        compose.onNodeWithContentDescription("Daha çox").performClick()
        compose.onNodeWithText("Yoxlanılır...").assertIsDisplayed()
        compose.onNodeWithTag("menu_update").assertIsNotEnabled()
    }

    @Test
    fun tables_menu_has_no_update_item_without_updates() {
        loggedIn()
        compose.onNodeWithContentDescription("Daha çox").performClick()
        compose.onNodeWithText("Yeniləməni yoxla").assertDoesNotExist()
    }

    private fun loggedIn(): WaiterState {
        pairedStore()
        val state = newState()
        compose.setContent { WaiterApp(state) }
        enterPin("1234")
        settle { state.screen == WaiterScreen.Tables && state.tables.isNotEmpty() }
        return state
    }

    private fun enterPin(pin: String) {
        pin.forEach { compose.onNodeWithText(it.toString()).performClick() }
    }

    private fun posted(path: String): List<J> = synchronized(posts) { posts.filter { it.first == path }.map { it.second } }

    @Test
    fun move_item_marks_source_and_adds_to_busy_table() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 3").performClick()
        settle { state.detail != null }
        compose.onNodeWithTag("line_1").performClick()
        compose.onNodeWithTag("move_quantity").assertTextEquals("2")
        compose.onNodeWithContentDescription("Azalt").performClick()
        screenShot("order_move_dialog")
        compose.onNodeWithText("Başqa masaya köçür").performClick()
        settle { state.screen == WaiterScreen.Tables }
        compose.onNodeWithText("1 × Plov köçürülür — hədəf masaya toxunun").assertIsDisplayed()
        shot("tables_moving_item")

        // Kassa kimi: dolu masaya toxunanda təsdiq soruşulmur
        settle { state.tables.isNotEmpty() }
        compose.onNodeWithTag("table_1").performClick()
        settle { posted("/dashboard/orders/items/1/move").isNotEmpty() && state.moving == null }
        val body = posted("/dashboard/orders/items/1/move").single()
        assertEquals(1L, body["to_table_id"].long)
        assertEquals(1L, body["quantity"].long)
        compose.onNodeWithText("Köçürüldü.").assertIsDisplayed()
    }

    @Test
    fun transfer_to_busy_table_asks_to_merge() {
        val state = loggedIn()
        compose.onNodeWithText("Masa 3").performClick()
        settle { state.detail != null }
        compose.onNodeWithContentDescription("Masanı köçür").performClick()
        settle { state.transferring != null }
        compose.onNodeWithText("Masa 3 köçürülür — hədəf masaya toxunun (dolu masa seçilsə hesablar birləşir)").assertIsDisplayed()
        shot("tables_transfer")
        compose.onNodeWithTag("table_2").performClick()
        settle { posted("/dashboard/orders/transfer").isNotEmpty() }
        assertEquals(2L, posted("/dashboard/orders/transfer").single()["to_table_id"].long)
    }

    @Test
    fun waiter_calls_show_badge_and_ack() {
        callsJson = """{"calls":[{"id":"a1b2","table_id":3,"title":"Masa 3","floor":"Zal","time":"12:40","minutes":2}]}"""
        val state = loggedIn()
        settle { state.calls.isNotEmpty() }
        compose.onNodeWithTag("calls_banner").assertIsDisplayed()
        compose.onNodeWithText("Masa 3 çağırır · 12:40").assertIsDisplayed()
        shot("tables_waiter_call")
        compose.onNodeWithTag("calls_banner").performClick()
        settle { state.screen == WaiterScreen.Calls }
        shot("calls")
        callsJson = """{"calls":[]}"""
        compose.onNodeWithText("Gördüm").performClick()
        settle { posted("/dashboard/waiter-calls/ack").isNotEmpty() && state.calls.isEmpty() }
        assertEquals(listOf("a1b2"), posted("/dashboard/waiter-calls/ack").single()["ids"].items.map { it.str })
    }

    @Test
    fun reservations_hidden_without_scope() {
        loggedIn()
        compose.onNodeWithContentDescription("Rezervlər").assertDoesNotExist()
    }

    /** Kassa kimi: saytın "avtomatik kilid" müddəti keçəndə PIN ekranı, göndərilməmiş səbət silinir; toxunuş taymeri sıfırlayır. */
    @Test
    fun idle_lock_returns_to_pin_after_the_bootstrap_timeout() {
        bootstrap = BOOTSTRAP.replace("\"is_admin\":false}", "\"is_admin\":false},\"terminalSettings\":{\"lockTimeout\":30}")
        val state = loggedIn()
        assertEquals(30, state.lockTimeout)
        compose.onNodeWithText("Masa 1").performClick()
        settle { state.screen is WaiterScreen.Order }
        state.cart.add(app.alfapos.shared.waiter.MenuItem(12, "Dolma", 650, 1))

        // 20 saniyə sonra toxunuş: taymer sıfırlanır, daha 20 saniyədə kilid yoxdur
        now += 20_000
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Masa 1").performClick()
        now += 20_000
        compose.mainClock.advanceTimeBy(2_000)
        assertTrue(state.screen is WaiterScreen.Order)

        now += 11_000
        settle { state.screen == WaiterScreen.Pin }
        assertTrue(state.cart.lines.isEmpty())
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
    }

    /** Fonda müddət keçib: önə qayıdandan dərhal sonrakı toxunuş masanı açmır, PIN ekranı çıxır. */
    @Test
    fun first_touch_after_returning_from_background_lands_on_pin() {
        bootstrap = BOOTSTRAP.replace("\"is_admin\":false}", "\"is_admin\":false},\"terminalSettings\":{\"lockTimeout\":30}")
        val state = loggedIn()
        compose.runOnIdle { Snapshot.withMutableSnapshot { state.foreground = false } }
        compose.waitForIdle()
        now += 120_000

        // onStart-sız qayıdış (ən pis hal): döngünün ilk saniyəsi keçmədən masaya toxunulur
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { Snapshot.withMutableSnapshot { state.foreground = true } }
        compose.onNodeWithText("Masa 1").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(WaiterScreen.Pin, state.screen)
        compose.onNodeWithText("PIN kodunuzu daxil edin").assertIsDisplayed()
    }

    /** MainActivity.onStart kimi: önə qayıdanda kilid toxunuşdan əvvəl yoxlanır. */
    @Test
    fun returning_to_foreground_locks_before_anything_else() {
        bootstrap = BOOTSTRAP.replace("\"is_admin\":false}", "\"is_admin\":false},\"terminalSettings\":{\"lockTimeout\":30}")
        val state = loggedIn()
        compose.runOnIdle { Snapshot.withMutableSnapshot { state.foreground = false } }
        now += 31_000
        compose.runOnIdle { Snapshot.withMutableSnapshot { assertTrue(state.lockIfIdle()); state.foreground = true } }
        assertEquals(WaiterScreen.Pin, state.screen)
    }

    @Test
    fun no_idle_lock_when_the_site_turns_it_off() {
        val state = loggedIn()
        assertEquals(0, state.lockTimeout)
        now += 3_600_000
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(WaiterScreen.Tables, state.screen)
    }

    /** Tətbiq fonda (onStop): masalar və çağırışlar yoxlanmır; önə qayıdanda yenidən başlayır. */
    @Test
    fun polling_stops_in_background_and_resumes_in_foreground() {
        val state = loggedIn()
        val polls = { synchronized(requested) { requested.count { it == "/dashboard/orders/board" || it == "/dashboard/waiter-calls" } } }
        settle { requested.contains("/dashboard/waiter-calls") }

        compose.runOnIdle { Snapshot.withMutableSnapshot { state.foreground = false } }
        compose.waitForIdle()
        val stopped = polls()
        compose.mainClock.advanceTimeBy(60_000)
        compose.waitForIdle()
        assertEquals(stopped, polls())

        compose.runOnIdle { Snapshot.withMutableSnapshot { state.foreground = true } }
        settle { polls() >= stopped + 2 }
    }

    @Test
    fun reservations_list_and_new_form() {
        bootstrap = BOOTSTRAP.replace("\"scopes\":[\"ORDERS\"]", "\"scopes\":[\"ORDERS\",\"RESERVATIONS\"]")
        val state = loggedIn()
        compose.onNodeWithContentDescription("Rezervlər").performClick()
        settle { state.reservationDay != null }
        compose.onNodeWithText("Nigar").assertIsDisplayed()
        compose.onNodeWithText("+994501112233").assertIsDisplayed()
        compose.onNodeWithText("4 nəfər · Zal · Masa 3").assertIsDisplayed()
        shot("reservations")
        compose.onNodeWithText("Gəldi").performClick()
        settle { posts.any { it.first == "/dashboard/reservations/9" } }
        assertEquals("arrived", posted("/dashboard/reservations/9").single()["status"].str)

        compose.onNodeWithText("Yeni rezerv").performClick()
        settle { state.reservationDraft != null }
        shot("reservation_form")
        compose.onNodeWithTag("reservation_name").performTextInput("Elvin")
        compose.onNodeWithText("Saxla").performClick()
        settle { posted("/dashboard/reservations").isNotEmpty() }
        val body = posted("/dashboard/reservations").single()
        assertEquals("Elvin", body["customer_name"].str)
        assertEquals(2L, body["people"].long)
    }

    @Test
    fun change_connection_asks_then_returns_to_pair() {
        pairedStore()
        val state = newState()
        compose.setContent { WaiterApp(state) }
        compose.onNodeWithContentDescription("Menyu").performClick()
        compose.onNodeWithText("Bağlantını dəyiş").performClick()
        compose.onNodeWithText("Telefon restorandan ayrılacaq. Yenidən qoşmaq üçün yeni kod lazımdır.").assertIsDisplayed()
        screenShot("pin_change_connection")
        compose.onNodeWithText("Ayrıl").performClick()
        settle { state.screen == WaiterScreen.Pair }
        assertEquals(null, store.load())
        compose.onNodeWithText("AlfaPOS Ofisiant").assertIsDisplayed()
    }

    @Test
    fun printer_search_lists_found_printers_and_stores_the_picked_one() {
        network.open = setOf("192.168.1.12", "192.168.1.87")
        val state = loggedIn()
        state.openPrinters()
        settle { state.screen == WaiterScreen.Printers }
        compose.onNodeWithTag("printer_search").performClick()
        settle { compose.onAllNodesWithText("2 printer tapıldı (9100 portu açıqdır). Sınaq çapı gələni seçin.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("192.168.1.12").assertIsDisplayed()
        screenShot("printers_search")
        compose.onNodeWithTag("pick_kitchen_192.168.1.87").performClick()
        assertEquals("192.168.1.87", printerStore.get("printer.kitchen"))
        compose.onNodeWithTag("pick_receipt_192.168.1.12").performClick()
        assertEquals("192.168.1.12", printerStore.get("printer.receipt"))
        compose.onNodeWithText("Bağla").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Qəbz printeri: 192.168.1.12").assertIsDisplayed()
        compose.onNodeWithTag("printer_kitchen").assertTextContains("192.168.1.87")
    }

    @Test
    fun printer_settings_from_tables_menu_saves_addresses() {
        bootstrap = BOOTSTRAP.replace("\"tables\":[", "\"departments\":[{\"id\":5,\"name\":\"Bar\",\"print_at\":\"pos\"},{\"id\":7,\"name\":\"Qəlyan\",\"print_at\":\"none\"}],\"tables\":[")
        val state = loggedIn()
        compose.onNodeWithContentDescription("Daha çox").performClick()
        screenShot("tables_menu")
        compose.onNodeWithText("Printerlər").performClick()
        settle { state.screen == WaiterScreen.Printers }
        compose.onNodeWithText("Bar printeri (boş = mətbəx printeri)").assertIsDisplayed()
        compose.onNodeWithText("Qəlyan printeri (boş = mətbəx printeri)").assertDoesNotExist()
        compose.onNodeWithTag("printer_receipt").performTextInput("192.168.1.50")
        compose.onNodeWithTag("printer_department_5").performTextInput("192.168.1.55")
        shot("printers")
        compose.onNodeWithText("Saxla").performClick()
        assertEquals("192.168.1.50", printerStore.get("printer.receipt"))
        assertEquals("192.168.1.55", printerStore.get("printer.kitchen.5"))
        compose.onNodeWithText("Printer ayarları saxlanıldı.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Geri").performClick()
        settle { state.screen == WaiterScreen.Tables }
    }

    @Test
    fun check_button_prints_table_bill() {
        printerStore.set("printer.receipt", "10.0.0.1")
        val state = loggedIn()
        compose.onNodeWithText("Masa 3").performClick()
        settle { state.detail != null }
        shot("order_check_button")
        compose.onNodeWithContentDescription("Hesab çeki").performClick()
        settle { printer.printed.isNotEmpty() }
        val (address, doc) = printer.printed.single()
        assertEquals("10.0.0.1", address)
        assertEquals("Masa 3", (doc as PrintDoc.Check).bill.title)
    }

    @Test
    fun kitchen_print_failure_shows_banner_but_order_is_sent() {
        bootstrap = BOOTSTRAP.replace("\"tables\":[", "\"autoPrintKot\":true,\"tables\":[")
        sendJson = """{"message":"ok","order":{"id":43,"token_no":9},"print_departments":[{"id":null,"name":"Mətbəx"}]}"""
        printerStore.set("printer.kitchen", "10.0.0.9")
        printer.fail = "Printerə çatmaq olmadı (10.0.0.9:9100): connect timed out"
        val state = loggedIn()
        compose.onNodeWithText("Masa 1").performClick()
        compose.onNodeWithText("Menyu").performClick()
        compose.onNodeWithTag("add_11").performClick()
        compose.onNodeWithText("Səbət · 1").performClick()
        compose.onNodeWithTag("send").performClick()
        settle { state.screen == WaiterScreen.Tables && state.printError != null }
        assertEquals(1, sent.size)
        assertTrue(state.cart.lines.isEmpty())
        compose.onNodeWithText("Masa 1: sifariş mətbəxə getdi").assertIsDisplayed()
        compose.onNodeWithTag("print_error").assertIsDisplayed()
        compose.onNodeWithText("Mətbəx çeki: Printerə çatmaq olmadı (10.0.0.9:9100): connect timed out").assertIsDisplayed()
        shot("tables_print_error")
        compose.onNodeWithTag("print_error").performClick()
        settle { state.printError == null }
        compose.onNodeWithTag("print_error").assertDoesNotExist()
    }

    companion object {
        /** Ekran şəkilləri günə bağlıdır: saat sabitdir (2026-11-27 12:00, UTC). */
        const val TODAY = "2026-11-27"
        private val NOW = java.time.Instant.parse("${TODAY}T12:00:00Z").toEpochMilli()

        /** Bu günün rezervi (server UTC verir). */
        val RESERVATIONS: String
            get() {
                val today = TODAY
                return """
                    {"view":"reservations.index","data":{
                      "reservations":{"current_page":1,"last_page":1,"data":[
                        {"id":9,"customer_name":"Nigar","phone":"+994501112233","store_table_id":3,"reserved_at":"${today}T12:00:00.000000Z","people":4,"status":"booked","notes":"Ad günü",
                         "table":{"id":3,"title":"Masa 3","floor":"Zal"}}
                      ]},
                      "plan":[{"id":3,"title":"Masa 3","floor":"Zal","label":"Zal · Masa 3","seats":2,"reservations":[]},
                              {"id":1,"title":"Masa 1","floor":"Zal","label":"Zal · Masa 1","seats":4,"reservations":[]}]
                    }}
                """.trimIndent()
            }

        val BOOTSTRAP = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"],"is_admin":false},
             "items":[
               {"id":12,"title":"Dolma","price":"6.50","category_id":1,"enabled":true,"stock":null,"out_ingredients":[]},
               {"id":11,"title":"Plov","price":"8.00","category_id":1,"enabled":true,"stock":null,"out_ingredients":[]},
               {"id":15,"title":"Çay","price":"2.50","category_id":2,"enabled":true,"stock":null,"out_ingredients":[]},
               {"id":20,"title":"Kabab","price":"10.00","half_price":"6.00","category_id":1,"enabled":true,"stock":null,"out_ingredients":[],
                "variants":[{"id":201,"title":"Adi","price":10},{"id":202,"title":"Böyük","price":16}],
                "addons":[{"id":301,"title":"Sous","price":1},{"id":302,"title":"Pendir","price":1.5}]}
             ],
             "categories":[{"id":1,"title":"İsti yeməklər"},{"id":2,"title":"İçkilər"}],
             "tables":[
               {"id":1,"title":"Masa 1","floor":"Zal","seats":4},
               {"id":2,"title":"Masa 2","floor":"Zal","seats":4},
               {"id":3,"title":"Masa 3","floor":"Zal","seats":2},
               {"id":4,"title":"Kabinet","floor":"Zal","seats":8}
             ]}
        """.trimIndent()

        /** Biznes lunch modulu açıq: 11:30–15:00 günün naharı, 16:00–18:00 axşam dəsti. */
        val BOOTSTRAP_LUNCH = BOOTSTRAP.trimEnd().removeSuffix("}") + """,
             "meta":{"modules":["business_lunch"]},
             "lunches":[
               {"id":5,"title":"Günün naharı","price":12,"from":"11:30","until":"15:00",
                "dishes":[{"id":11,"title":"Plov","price":8},{"id":16,"title":"Mərci şorbası","price":3},{"id":15,"title":"Çay","price":2.5}]},
               {"id":6,"title":"Axşam dəsti","price":20,"from":"16:00","until":"18:00","dishes":[{"id":20,"title":"Kabab","price":10}]}
             ]}
        """.trimIndent()

        val KITCHEN = """
            {"shop":"Dükan","token":9,"place":"Zalda · Zal · Masa 1","time":"27.11.2026 13:05 · Aysel","is_addition":false,"show_prices":false,
             "slips":[{"department_id":null,"title":"MƏTBƏX ÇEKİ (KOT)","groups":[{"name":"Mətbəx","items":[{"qty":1,"title":"Plov","total":8}]}]}]}
        """.trimIndent()

        val BOARD = """
            [{"key":"t3","title":"Masa 3","floor":"Zal","is_table":true,"unpaid_ids":[41,42],"due":"18.50",
              "orders":[
                {"id":41,"time":"12:40","waiter":"Aysel","items":[{"id":1,"title":"Plov","qty":2,"total":16,"status":"preparing","status_label":"Hazırlanır","notes":"Acı olmasın"}]},
                {"id":42,"time":"12:55","waiter":"Aysel","items":[{"id":2,"title":"Çay","variant":"Böyük","qty":1,"total":2.5,"status":"created","status_label":"Gözləyir"}]}
              ]}]
        """.trimIndent()

        val BOARD_AFTER_SEND = """
            [{"key":"t1","title":"Masa 1","floor":"Zal","is_table":true,"unpaid_ids":[43],"due":"22.50",
              "orders":[{"id":43,"time":"13:05","waiter":"Aysel","items":[]}]},
             ${BOARD.trim().removePrefix("[").removeSuffix("]")}]
        """.trimIndent()
    }
}
