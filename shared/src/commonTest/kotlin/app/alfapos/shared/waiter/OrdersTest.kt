package app.alfapos.shared.waiter

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.net.Offline
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.waiter.ui.WaiterState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OrdersTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: (HttpRequestData) -> String): ApiClient =
        ApiClient("https://alfapos.app", MockEngine { request -> respond(handler(request), HttpStatusCode.OK, json) })

    private fun body(request: HttpRequestData): J = J.parse((request.body as TextContent).text)

    @Test
    fun board_parses_tables_and_open_orders() = runTest {
        var path = ""
        val orders = WaiterOrders(api { request -> path = request.url.encodedPath; BOARD })
        val cards = orders.board()
        assertEquals("/dashboard/orders/board", path)
        // Masasız (özü aparır) qrup masalar siyahısına düşmür
        assertEquals(listOf(TableCard(3, "Masa 3", "Zal", 41, 1850, "Aysel")), cards)
    }

    @Test
    fun free_tables_come_from_bootstrap_and_busy_ones_from_board() {
        val menu = WaiterMenu.from(J.parse(BOOTSTRAP))
        val busy = listOf(TableCard(3, "Masa 3", "Zal", 41, 1850, "Aysel"))
        val merged = WaiterOrders.withFreeTables(menu.tables, busy)
        assertEquals(listOf(1L, 3L), merged.map { it.id })
        assertEquals(TableCard(1, "Masa 1", "Zal", null, 0, null), merged[0])
        assertEquals(busy[0], merged[1])
    }

    @Test
    fun bootstrap_menu_skips_hidden_and_weighed_items() {
        val menu = WaiterMenu.from(J.parse(BOOTSTRAP))
        assertEquals(listOf("Dolma", "Plov"), menu.items.map { it.name })
        assertEquals(MenuItem(11, "Plov", 800, 1, soldOut = false), menu.items[1])
        assertTrue(menu.items[0].soldOut)
        assertEquals(listOf(MenuCategory(1, "İsti yeməklər")), menu.categories)
    }

    @Test
    fun order_reads_lines_of_the_table() = runTest {
        val orders = WaiterOrders(api { BOARD })
        val detail = orders.order(42)
        assertEquals(3L, detail.tableId)
        assertEquals(listOf(41L, 42L), detail.orderIds)
        assertEquals(1850, detail.total)
        assertEquals(listOf("Plov", "Çay"), detail.lines.map { it.name })
        assertEquals(OrderLine(1, "Plov", null, 2, 1600, "Acı olmasın", "Hazırlanır", cancelled = false), detail.lines[0])
        assertEquals("Böyük", detail.lines[1].detail)
    }

    @Test
    fun order_missing_from_board_is_an_error() = runTest {
        val orders = WaiterOrders(api { BOARD })
        val error = assertFailsWith<ApiError> { orders.order(999) }
        assertEquals(404, error.status)
    }

    @Test
    fun send_posts_lines_to_the_table() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"message":"Sifariş mətbəxə göndərildi.","order":{"id":77,"token_no":5}}""" })
        val id = orders.send(
            3,
            listOf(CartLine(11, "Plov", 2, 800, "Acı olmasın"), CartLine(12, "Dolma", 1, 650, "")),
            "Tez olsun",
            "6f1c2b8e-1d2a-4c3b-9e4f-0a1b2c3d4e5f",
        )
        assertEquals(77, id)
        val sent = request!!
        assertEquals(HttpMethod.Post, sent.method)
        assertEquals("/dashboard/pos/orders", sent.url.encodedPath)
        val b = body(sent)
        assertEquals("kitchen", b["action"].str)
        assertEquals("dinein", b["delivery_type"].str)
        assertEquals(3, b["store_table_id"].long)
        assertEquals("Tez olsun", b["notes"].str)
        assertEquals("6f1c2b8e-1d2a-4c3b-9e4f-0a1b2c3d4e5f", b["client_uuid"].str)
        assertEquals(false, b["no_service_charge"].bool)
        assertEquals(2, b["cart"].items.size)
        val first = b["cart"][0]
        assertEquals(11, first["menu_item_id"].long)
        assertEquals(2, first["quantity"].long)
        assertEquals(false, first["is_half"].bool)
        assertEquals(0, first["addon_ids"].items.size)
        assertEquals("Acı olmasın", first["notes"].str)
        assertFalse(b["cart"][1].has("notes"))
    }

    @Test
    fun send_reuses_client_uuid_on_retry() = runTest {
        var offline = true
        val uuids = mutableListOf<String>()
        val engine = MockEngine { request ->
            uuids += body(request)["client_uuid"].str.orEmpty()
            if (offline) throw Exception("no route")
            respond("""{"order":{"id":${70 + uuids.size},"token_no":1}}""", HttpStatusCode.OK, json)
        }
        val orders = WaiterOrders(ApiClient("https://alfapos.app", engine))
        val cart = WaiterCart()
        cart.open(3)
        cart.add(MenuItem(11, "Plov", 800, 1))

        assertFailsWith<Offline> { cart.send(orders) }
        assertEquals(1, cart.lines.size)
        offline = false
        assertEquals(72, cart.send(orders))

        assertEquals(2, uuids.size)
        assertEquals(uuids[0], uuids[1])
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(uuids[0]))
        assertTrue(cart.lines.isEmpty())
        assertNull(cart.pendingUuid)

        // Uğurdan sonra yeni səbət yeni uuid ilə gedir
        cart.add(MenuItem(12, "Dolma", 650, 1))
        cart.send(orders)
        assertNotEquals(uuids[0], uuids[2])
    }

    @Test
    fun cart_merges_same_item_and_drops_zero_quantity() {
        val cart = WaiterCart()
        cart.open(3)
        val plov = MenuItem(11, "Plov", 800, 1)
        cart.add(plov)
        cart.add(plov)
        assertEquals(2, cart.quantity(11))
        assertEquals(1600, cart.total)
        cart.setQuantity(cart.lines[0], 0)
        assertTrue(cart.lines.isEmpty())
    }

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

    companion object {
        val BOARD = """
            [
              {"key":"t3","title":"Masa 3","floor":"Zal","is_table":true,"unpaid_ids":[41,42],"orders_total":18.5,"due":"18.50",
               "orders":[
                 {"id":41,"token_no":7,"time":"12:40","status":"created","payment_status":"pending","waiter":"Aysel",
                  "items":[{"id":1,"title":"Plov","variant":null,"addons":"","qty":2,"price":8,"total":16,"status":"preparing","status_label":"Hazırlanır","notes":"Acı olmasın","gift":false}]},
                 {"id":42,"token_no":8,"time":"12:55","status":"created","payment_status":"pending","waiter":"Aysel",
                  "items":[{"id":2,"title":"Çay","variant":"Böyük","addons":"","qty":1,"price":2.5,"total":2.5,"status":"created","status_label":"Gözləyir","notes":null,"gift":false}]}
               ]},
              {"key":"o50","title":"Özü aparır","floor":null,"is_table":false,"unpaid_ids":[50],"due":5,
               "orders":[{"id":50,"waiter":"Aysel","items":[]}]}
            ]
        """.trimIndent()

        val BOOTSTRAP = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"],"is_admin":false},
             "items":[
               {"id":12,"title":"Dolma","price":"6.50","category_id":1,"enabled":true,"stock":0,"out_ingredients":[]},
               {"id":13,"title":"Gizli","price":"1.00","category_id":1,"enabled":false},
               {"id":14,"title":"Pendir","price":"12.00","category_id":1,"enabled":true,"sold_by_weight":true},
               {"id":11,"title":"Plov","price":"8.00","category_id":1,"enabled":true,"stock":null,"out_ingredients":[]}
             ],
             "categories":[{"id":1,"title":"İsti yeməklər","image":null}],
             "tables":[
               {"id":1,"title":"Masa 1","floor":"Zal","label":"Zal · Masa 1","seats":4},
               {"id":3,"title":"Masa 3","floor":"Zal","label":"Zal · Masa 3","seats":2}
             ]}
        """.trimIndent()
    }
}
