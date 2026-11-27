package app.alfapos.shared.waiter

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.J
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaiterStateTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = ConnectionStore(MemoryStore())
    private var board = "[]"
    private var orderResponse = """{"order":{"id":90,"token_no":1}}"""
    private val sent = mutableListOf<J>()
    private var postOffline = false
    private var bootstrap = BOOTSTRAP
    private var calls = """{"calls":[{"id":"a1b2","table_id":3,"title":"Masa 3","floor":"Zal","time":"12:40","minutes":2}]}"""
    private val posts = mutableListOf<Pair<String, J>>()

    /** Göndəriş sorğusu gəldi / buraxılır (sorğu gedərkən kilid testi). */
    private var sendStarted: CompletableDeferred<Unit>? = null
    private var sendGate: CompletableDeferred<Unit>? = null

    /** Hər sorğu: metod + yol. */
    private val requests = mutableListOf<String>()

    private val engine = MockEngine { request ->
        requests += request.method.value + " " + request.url.encodedPath
        when (request.url.encodedPath) {
            "/native/login" -> respond("""{"user":{"id":7,"name":"Aysel"}}""", HttpStatusCode.OK, json)
            "/native/bootstrap" -> respond(bootstrap, HttpStatusCode.OK, json)
            "/dashboard/orders/board" -> respond(board, HttpStatusCode.OK, json)
            "/dashboard/pos/orders" -> {
                sendStarted?.complete(Unit)
                sendGate?.await()
                sent += J.parse((request.body as TextContent).text)
                if (postOffline) throw Exception("connection reset")
                respond(orderResponse, HttpStatusCode.OK, json)
            }
            "/dashboard/waiter-calls" -> respond(calls, HttpStatusCode.OK, json)
            else -> {
                if (request.method.value == "POST") posts += request.url.encodedPath to J.parse((request.body as TextContent).text)
                respond("""{"message":"Köçürüldü."}""", HttpStatusCode.OK, json)
            }
        }
    }

    private suspend fun loggedIn(): WaiterState {
        store.save(Connection("https://alfapos.app", "K1", "Dükan", false))
        val state = WaiterState(WaiterAuth(store, { ApiClient(it, engine) }), store)
        state.login("1234")
        state.refreshTables()
        assertEquals(WaiterScreen.Tables, state.screen)
        return state
    }

    private fun WaiterState.table(id: Long): TableCard = tables.first { it.id == id }

    @Test
    fun busy_stays_on_until_all_guarded_calls_finish() = runTest {
        val store = ConnectionStore(MemoryStore())
        val state = WaiterState(WaiterAuth(store, { ApiClient(it, MockEngine { respond("{}") }) }), store)
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val a = async { state.guarded { first.await() } }
        val b = async { state.guarded { second.await() } }
        yield()
        assertTrue(state.busy)
        first.complete(Unit)
        a.await()
        assertTrue(state.busy)
        second.complete(Unit)
        b.await()
        assertFalse(state.busy)
    }

    @Test
    fun open_table_that_became_busy_finds_the_new_order() = runTest {
        val state = loggedIn()
        val stale = state.table(1)
        assertFalse(stale.busy)
        state.openTable(stale)
        // Masa açıq ikən başqa ofisiant (və ya kassa) sifariş verir
        board = BOARD_T1
        state.loadOrder(stale)

        val screen = state.screen as WaiterScreen.Order
        assertEquals(43L, screen.table.orderId)
        assertTrue(screen.table.hourly)
        assertNotNull(state.detail)
        assertEquals(listOf(43L), state.detail!!.orderIds)
        assertTrue(state.table(1).busy)
    }

    @Test
    fun free_table_with_hourly_billing_opens_with_one_guest() = runTest {
        val state = loggedIn()
        state.openTable(state.table(1))
        state.loadOrder(state.table(1))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        state.send()

        assertEquals(true, sent.single()["hourly"].bool)
        assertEquals(1, sent.single()["guest_count"].long)
        assertEquals(WaiterScreen.Tables, state.screen)
    }

    @Test
    fun busy_table_without_hourly_account_sends_no_hourly() = runTest {
        board = BOARD_T3
        val state = loggedIn()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        state.send()

        assertEquals(false, sent.single()["hourly"].bool)
        assertTrue(sent.single()["guest_count"].isNull)
    }

    @Test
    fun busy_hourly_table_sends_one_guest_like_the_kassa() = runTest {
        board = BOARD_T1
        val state = loggedIn()
        state.openTable(state.table(1))
        state.loadOrder(state.table(1))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        state.send()

        assertEquals(true, sent.single()["hourly"].bool)
        assertEquals(1, sent.single()["guest_count"].long)
    }

    @Test
    fun duplicate_with_newer_lines_stays_on_order_with_message() = runTest {
        val state = loggedIn()
        state.openTable(state.table(1))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        // Sorğu serverə çatır, cavab itir
        postOffline = true
        state.send()
        assertNotNull(state.error)
        // Ofisiant xətadan sonra yeni məhsul əlavə edir, təkrarda server əvvəlkini duplicate:true ilə qaytarır
        state.cart.add(MenuItem(12, "Dolma", 650, 1))
        postOffline = false
        orderResponse = """{"duplicate":true,"order":{"id":90,"token_no":1}}"""
        state.send()

        assertTrue(state.screen is WaiterScreen.Order)
        assertEquals(WaiterState.DUPLICATE_MESSAGE, state.error)
        assertEquals(listOf(12L), state.cart.lines.map { it.menuItemId })
        assertEquals(sent[0]["client_uuid"].str, sent[1]["client_uuid"].str)
    }

    private fun posted(path: String): List<J> = posts.filter { it.first == path }.map { it.second }

    @Test
    fun reservations_hidden_without_scope() = runTest {
        val state = loggedIn()
        assertFalse(state.canReserve)
        state.openReservations()
        assertEquals(WaiterScreen.Tables, state.screen)

        bootstrap = BOOTSTRAP.replace("\"scopes\":[\"ORDERS\"]", "\"scopes\":[\"ORDERS\",\"RESERVATIONS\"]")
        val allowed = loggedIn()
        assertTrue(allowed.canReserve)
        allowed.openReservations()
        assertEquals(WaiterScreen.Reservations, allowed.screen)
    }

    @Test
    fun admin_sees_reservations_without_the_scope() = runTest {
        bootstrap = BOOTSTRAP.replace("\"is_admin\":false", "\"is_admin\":true")
        val admin = loggedIn()
        assertTrue(admin.staff!!.isAdmin)
        assertTrue(admin.canReserve)
        admin.openReservations()
        assertEquals(WaiterScreen.Reservations, admin.screen)
    }

    /** Kassanın startMoveItem / startTransfer-i kimi: mənbə masanın göndərilməmiş səbəti köçürmədə silinir. */
    @Test
    fun move_and_transfer_drop_the_unsent_cart() = runTest {
        board = BOARD_BOTH
        val state = loggedIn()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        state.startMoveItem(state.detail!!.lines.first(), quantity = 1)
        assertTrue(state.cart.lines.isEmpty())

        state.clearModes()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.cart.add(MenuItem(11, "Plov", 800, 2))
        state.startTransfer()
        assertTrue(state.cart.lines.isEmpty())
        assertEquals(3L, state.transferring?.id)
    }

    /** Server vaxtı oxunmayan rezerv: status düyməsi boş "reserved_at" göndərmir, forma açılır. */
    @Test
    fun reservation_without_a_time_sends_no_status_change() = runTest {
        bootstrap = BOOTSTRAP.replace("\"scopes\":[\"ORDERS\"]", "\"scopes\":[\"ORDERS\",\"RESERVATIONS\"]")
        val state = loggedIn()
        state.openReservations()
        val broken = Reservation(9, "Nigar", null, null, null, "", "", 2, "booked", null)
        assertFalse(broken.hasTime)

        state.setReservationStatus(broken, "arrived")
        assertTrue(requests.none { it.startsWith("PUT ") })
        assertEquals(WaiterState.NO_TIME, state.error)
        assertNotNull(state.reservationDraft)

        state.saveReservation()
        assertTrue(requests.none { it.startsWith("PUT ") })
        assertEquals(WaiterState.NO_TIME, state.error)
    }

    /** Avtomatik kilid: bootstrap-dakı terminalSettings.lockTimeout (saniyə) keçəndə PIN ekranı, səbət silinir. */
    @Test
    fun idle_lock_follows_the_bootstrap_timeout() = runTest {
        var now = 1_000_000L
        app.alfapos.shared.clockOverride = { now }
        try {
            bootstrap = BOOTSTRAP.replace("\"is_admin\":false}", "\"is_admin\":false},\"terminalSettings\":{\"lockTimeout\":60}")
            val state = loggedIn()
            assertEquals(60, state.lockTimeout)
            state.openTable(state.table(1))
            state.cart.add(MenuItem(11, "Plov", 800, 1))

            now += 59_000
            state.lockIfIdle()
            assertTrue(state.screen is WaiterScreen.Order)
            state.touched()
            now += 59_000
            state.lockIfIdle()
            assertTrue(state.screen is WaiterScreen.Order)

            now += 1_000
            state.lockIfIdle()
            assertEquals(WaiterScreen.Pin, state.screen)
            assertTrue(state.cart.lines.isEmpty())
            assertFalse(state.signedIn)
        } finally {
            app.alfapos.shared.clockOverride = null
        }
    }

    /** Sorğu gedərkən kilidlənib: göndərişin cavabı PIN ekranını Masalarla əvəz etmir. */
    @Test
    fun send_finishing_after_the_lock_keeps_the_pin_screen() = runTest {
        val state = loggedIn()
        state.openTable(state.table(1))
        state.loadOrder(state.table(1))
        state.cart.add(MenuItem(11, "Plov", 800, 1))
        val started = CompletableDeferred<Unit>().also { sendStarted = it }
        val gate = CompletableDeferred<Unit>().also { sendGate = it }
        val sending = async { state.send() }
        started.await()
        state.lockIdle()
        gate.complete(Unit)
        sending.await()
        assertEquals(1, sent.size)
        assertEquals(WaiterScreen.Pin, state.screen)
        assertNull(state.notice)
        state.toTables()
        assertEquals(WaiterScreen.Pin, state.screen)
    }

    @Test
    fun moving_item_to_busy_table_posts_without_confirmation() = runTest {
        board = BOARD_BOTH
        val state = loggedIn()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.startMoveItem(state.detail!!.lines.first(), quantity = 1)
        assertEquals(WaiterScreen.Tables, state.screen)
        assertEquals(ItemMove(1, "Plov", 1, 3), state.moving)

        // Mənbə masaya toxunmaq: sorğu getmir
        state.tapTable(state.table(3))
        assertEquals("Məhsul artıq bu masadadır — başqa masa seçin.", state.error)
        assertTrue(posted("/dashboard/orders/items/1/move").isEmpty())

        // Dolu masa: təsdiqsiz həmin hesaba əlavə olunur
        state.tapTable(state.table(1))
        val body = posted("/dashboard/orders/items/1/move").single()
        assertEquals(1, body["to_table_id"].long)
        assertEquals(1, body["quantity"].long)
        assertNull(state.moving)
        assertEquals("Köçürüldü.", state.notice)
        assertEquals(WaiterScreen.Tables, state.screen)
    }

    @Test
    fun transfer_to_busy_table_asks_to_merge_first() = runTest {
        board = BOARD_BOTH
        val state = loggedIn()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.startTransfer()
        assertEquals(3L, state.transferring?.id)

        state.tapTable(state.table(1))
        assertEquals(1L, state.merging?.id)
        assertTrue(posted("/dashboard/orders/transfer").isEmpty())

        state.confirmMerge()
        val body = posted("/dashboard/orders/transfer").single()
        assertEquals(3, body["from_table_id"].long)
        assertEquals(1, body["to_table_id"].long)
        assertNull(state.transferring)
        assertNull(state.merging)
    }

    @Test
    fun transfer_to_free_table_goes_at_once_and_back_cancels_mode() = runTest {
        board = BOARD_T3
        val state = loggedIn()
        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.startTransfer()
        assertTrue(state.back())
        assertNull(state.transferring)

        state.openTable(state.table(3))
        state.loadOrder(state.table(3))
        state.startTransfer()
        state.tapTable(state.table(1))
        assertEquals(1, posted("/dashboard/orders/transfer").single()["to_table_id"].long)
    }

    @Test
    fun waiter_calls_poll_and_ack() = runTest {
        val state = loggedIn()
        state.pollCalls()
        assertEquals(listOf("a1b2"), state.calls.map { it.id })
        state.ackCalls(state.calls)
        assertEquals(listOf("a1b2"), posted("/dashboard/waiter-calls/ack").single()["ids"].items.map { it.str })
        assertTrue(state.calls.isEmpty())
    }

    @Test
    fun change_connection_forgets_device_and_opens_pair() = runTest {
        val state = loggedIn()
        state.changeConnection()
        assertNull(store.load())
        assertEquals(WaiterScreen.Pair, state.screen)
        assertNull(state.staff)
        assertEquals("", state.shop)
        assertTrue(posted("/native/logout").isNotEmpty())
    }

    companion object {
        /** Masa 1 (saatla) və Masa 3 dolu. Getter: aşağıdakı sabitlərdən sonra hesablanır. */
        val BOARD_BOTH: String
            get() = "[" + BOARD_T1.trim().removeSurrounding("[", "]") + "," + BOARD_T3.trim().removeSurrounding("[", "]") + "]"

        val BOOTSTRAP = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"],"is_admin":false},
             "hourly":{"firstHour":5,"nextHour":3},
             "items":[{"id":11,"title":"Plov","price":"8.00","category_id":1,"enabled":true,"stock":null,"out_ingredients":[]}],
             "categories":[{"id":1,"title":"İsti yeməklər"}],
             "tables":[{"id":1,"title":"Masa 1","floor":"Zal","seats":4},{"id":3,"title":"Masa 3","floor":"Zal","seats":2}]}
        """.trimIndent()

        val BOARD_T1 = """
            [{"key":"t1","title":"Masa 1","floor":"Zal","is_table":true,"unpaid_ids":[43],"due":"8.00","hourly":{"guests":1,"minutes":5,"amount":5},
              "orders":[{"id":43,"time":"13:05","waiter":"Nicat","items":[{"id":5,"title":"Plov","qty":1,"total":8,"status":"created","status_label":"Gözləyir"}]}]}]
        """.trimIndent()

        val BOARD_T3 = """
            [{"key":"t3","title":"Masa 3","floor":"Zal","is_table":true,"unpaid_ids":[41],"due":"16.00",
              "orders":[{"id":41,"time":"12:40","waiter":"Aysel","items":[{"id":1,"title":"Plov","qty":2,"total":16,"status":"created","status_label":"Gözləyir"}]}]}]
        """.trimIndent()
    }
}
