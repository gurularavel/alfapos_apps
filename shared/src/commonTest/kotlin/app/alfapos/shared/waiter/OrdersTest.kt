package app.alfapos.shared.waiter

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.net.Offline
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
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
        assertEquals(SentOrder(77, duplicate = false), id)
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
        // Abunə yoxdursa açıq false gedir (server `hourly` olmayanda true götürür)
        assertTrue(b.has("hourly"))
        assertEquals(false, b["hourly"].bool)
        assertTrue(b["guest_count"].isNull)
    }

    @Test
    fun send_carries_variant_addons_and_half_portion() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"order":{"id":78}}""" })
        val cart = WaiterCart()
        cart.open(3)
        cart.add(KABAB, variant = KABAB.variants[1], addons = listOf(KABAB.addons[1], KABAB.addons[0]), half = true, quantity = 2, notes = "Az bişmiş")
        cart.add(MenuItem(11, "Plov", 800, 1))
        cart.send(orders)

        val line = body(request!!)["cart"][0]
        assertEquals(20, line["menu_item_id"].long)
        assertEquals(2, line["quantity"].long)
        assertEquals(202, line["variant_id"].long)
        assertEquals(listOf(302L, 301L), line["addon_ids"].items.map { it.long })
        assertEquals(true, line["is_half"].bool)
        assertEquals("Az bişmiş", line["notes"].str)
        // Seçimsiz məhsulda variant_id yoxdur
        val plain = body(request!!)["cart"][1]
        assertFalse(plain.has("variant_id"))
        assertEquals(false, plain["is_half"].bool)
    }

    @Test
    fun picker_price_and_merging_follow_the_kassa() {
        val cart = WaiterCart()
        cart.open(3)
        // Böyük 16.00, yarım porsiya 16 × 6/10 = 9.60, üstəgəl sous 1.00 və pendir 1.50
        cart.add(KABAB, KABAB.variants[1], KABAB.addons, half = true)
        assertEquals(1210, cart.lines[0].price)
        assertEquals("Böyük, Yarım porsiya, + Sous, + Pendir", cart.lines[0].subtitle)
        // Eyni seçim (əlavələrin sırası fərqli) bir sətirdə toplanır, başqa variant ayrı sətirdir
        cart.add(KABAB, KABAB.variants[1], KABAB.addons.reversed(), half = true)
        cart.add(KABAB, KABAB.variants[0])
        assertEquals(listOf(2, 1), cart.lines.map { it.quantity })
        assertEquals(1000, cart.lines[1].price)
    }

    @Test
    fun bootstrap_menu_reads_options_and_hourly_setting() {
        val menu = WaiterMenu.from(J.parse(BOOTSTRAP_OPTIONS))
        assertEquals(KABAB, menu.items.single())
        assertTrue(menu.items.single().needsPicker)
        assertTrue(menu.hourlyActive)
        assertFalse(WaiterMenu.from(J.parse(BOOTSTRAP)).hourlyActive)
    }

    @Test
    fun board_drops_groups_with_unreadable_table_key() = runTest {
        val orders = WaiterOrders(api {
            """[{"key":"tX","title":"?","is_table":true,"unpaid_ids":[60],"due":1,"orders":[]},
                {"key":"t5","title":"Masa 5","is_table":true,"unpaid_ids":[61],"due":2,"hourly":{"guests":2,"minutes":30,"amount":5},"orders":[]}]"""
        })
        val cards = orders.board()
        assertEquals(listOf(5L), cards.map { it.id })
        assertTrue(cards[0].hourly)
    }

    @Test
    fun seating_follows_the_kassa_hourly_rule() {
        val free = TableCard(1, "Masa 1", null, null, 0, null)
        val busy = TableCard(3, "Masa 3", null, 41, 1850, null)
        val busyHourly = busy.copy(hourly = true)
        // Boş masa saatla açılır, 1 nəfər
        assertEquals(Seating(true, 1), Seating.of(true, free))
        // Dolu masa: hesab saatla açılmayıbsa abunə yoxdur, saatladırsa kassa kimi yenə 1 nəfər gedir
        assertEquals(Seating(false, null), Seating.of(true, busy))
        assertEquals(Seating(true, 1), Seating.of(true, busyHourly))
        // Tenant-da abunə yoxdursa heç vaxt
        assertEquals(Seating(false, null), Seating.of(false, free))
        assertEquals(Seating(false, null), Seating.of(false, busyHourly))
    }

    @Test
    fun send_posts_hourly_and_guest_count() = runTest {
        val bodies = mutableListOf<J>()
        val orders = WaiterOrders(api { bodies += body(it); """{"order":{"id":79}}""" })
        val line = listOf(CartLine(11, "Plov", 1, 800, ""))
        orders.send(1, line, "", "6f1c2b8e-1d2a-4c3b-9e4f-0a1b2c3d4e5f", Seating(true, 1))
        orders.send(3, line, "", "7f1c2b8e-1d2a-4c3b-9e4f-0a1b2c3d4e5f", Seating(false, null))
        assertEquals(true, bodies[0]["hourly"].bool)
        assertEquals(1, bodies[0]["guest_count"].long)
        assertEquals(false, bodies[1]["hourly"].bool)
        assertTrue(bodies[1]["guest_count"].isNull)
    }

    @Test
    fun send_reuses_client_uuid_on_retry() = runTest {
        // Növbə ilə: şəbəkə yoxdur, server 503 verir, sonra uğur
        var mode = "offline"
        val uuids = mutableListOf<String>()
        val engine = MockEngine { request ->
            uuids += body(request)["client_uuid"].str.orEmpty()
            when (mode) {
                "offline" -> throw Exception("no route")
                "down" -> respond("""{"message":"Server Error"}""", HttpStatusCode.ServiceUnavailable, json)
                else -> respond("""{"order":{"id":${70 + uuids.size},"token_no":1}}""", HttpStatusCode.OK, json)
            }
        }
        val orders = WaiterOrders(ApiClient("https://alfapos.app", engine))
        val cart = WaiterCart()
        cart.open(3)
        cart.add(MenuItem(11, "Plov", 800, 1))

        assertFailsWith<Offline> { cart.send(orders) }
        assertEquals(1, cart.lines.size)
        mode = "down"
        val error = assertFailsWith<ApiError> { cart.send(orders) }
        assertEquals(503, error.status)
        assertEquals(1, cart.lines.size)
        assertEquals(uuids[0], cart.pendingUuid)
        mode = "ok"
        assertEquals(SentOrder(73, duplicate = false), cart.send(orders))

        assertEquals(3, uuids.size)
        assertEquals(1, uuids.toSet().size)
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(uuids[0]))
        assertTrue(cart.lines.isEmpty())
        assertNull(cart.pendingUuid)

        // Uğurdan sonra yeni səbət yeni uuid ilə gedir
        cart.add(MenuItem(12, "Dolma", 650, 1))
        cart.send(orders)
        assertNotEquals(uuids[0], uuids[3])
    }

    @Test
    fun duplicate_after_offline_keeps_lines_added_later() = runTest {
        // İlk sorğu serverə çatıb, cavab itib (Offline); təkrarda server əvvəlkini duplicate:true ilə qaytarır
        var offline = true
        val bodies = mutableListOf<J>()
        val engine = MockEngine { request ->
            bodies += body(request)
            if (offline) throw Exception("connection reset")
            respond("""{"message":"Bu satış artıq qəbul edilib.","duplicate":true,"order":{"id":70,"token_no":1}}""", HttpStatusCode.OK, json)
        }
        val orders = WaiterOrders(ApiClient("https://alfapos.app", engine))
        val plov = MenuItem(11, "Plov", 800, 1)
        val cart = WaiterCart()
        cart.open(3)
        cart.add(plov)

        assertFailsWith<Offline> { cart.send(orders) }
        // Ofisiant xətadan sonra səbəti dəyişir: bir plov da, yeni dolma
        cart.add(plov)
        cart.add(MenuItem(12, "Dolma", 650, 1))
        offline = false
        assertEquals(SentOrder(70, duplicate = true), cart.send(orders))

        assertEquals(bodies[0]["client_uuid"].str, bodies[1]["client_uuid"].str)
        // Server yalnız ilk səbəti (1 plov) qəbul edib: qalanı səbətdə qalır və yeni uuid ilə gedəcək
        assertEquals(listOf(11L to 1, 12L to 1), cart.lines.map { it.menuItemId to it.quantity })
        assertNull(cart.pendingUuid)
    }

    @Test
    fun bootstrap_menu_reads_business_lunches() {
        val menu = WaiterMenu.from(J.parse(BOOTSTRAP_LUNCH))
        assertEquals(listOf(NAHAR, SEHER, DEST), menu.lunches)
        // Kassanın onSaleNow-u kimi: from <= saat <= until (sərhədlər daxil), boş sərhəd yoxdur
        assertEquals(listOf(5L, 7L), menu.lunchesOnSale("12:30").map { it.id })
        assertEquals(listOf(5L, 7L), menu.lunchesOnSale("15:00").map { it.id })
        assertEquals(listOf(7L), menu.lunchesOnSale("15:01").map { it.id })
        assertEquals(listOf(6L, 7L), menu.lunchesOnSale("08:00").map { it.id })
        // Modul söndürülübsə (kassa: hasModule("business_lunch")) lunch yoxdur
        assertTrue(WaiterMenu.from(J.parse(BOOTSTRAP_LUNCH.replace("\"business_lunch\"", "\"portions\""))).lunches.isEmpty())
        assertTrue(WaiterMenu.from(J.parse(BOOTSTRAP)).lunches.isEmpty())
    }

    @Test
    fun send_carries_business_lunch_line_like_the_kassa() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"order":{"id":79}}""" })
        val cart = WaiterCart()
        cart.open(3)
        // Mərci çıxarılıb: qiymət dəyişmir. Eyni dəst eyni tərkiblə bir sətirdə toplanır, başqa tərkib ayrı sətirdir
        cart.addLunch(NAHAR, excluded = listOf(16))
        cart.addLunch(NAHAR, excluded = listOf(16))
        cart.addLunch(NAHAR)
        cart.add(MenuItem(11, "Plov", 800, 1))
        assertEquals(listOf(2, 1, 1), cart.lines.map { it.quantity })
        assertEquals(1200, cart.lines[0].price)
        assertEquals("Günün naharı", cart.lines[0].name)
        assertEquals("Plov, Çay", cart.lines[0].subtitle)
        assertEquals("Plov, Mərci, Çay", cart.lines[1].subtitle)
        // Menyudakı say: dəstin bütün tərkibləri; lunch içindəki plov məhsulun sayına düşmür
        assertEquals(3, cart.lunchQuantity(5))
        assertEquals(1, cart.quantity(11))
        assertEquals(4400, cart.total)
        cart.setNotes(cart.lines[1], "Çay sonra")
        cart.send(orders)

        val lines = body(request!!)["cart"]
        // Kassanın CartLine.payload()-u (lunch qolu): eyni açarlar və dəyərlər
        val lunch = lines[0]
        assertEquals(listOf("menu_item_id", "business_lunch_id", "excluded_item_ids", "is_half", "addon_ids", "quantity"), lunch.keys)
        assertTrue(lunch["menu_item_id"].isNull)
        assertEquals(5, lunch["business_lunch_id"].long)
        assertEquals(listOf(16L), lunch["excluded_item_ids"].items.map { it.long })
        assertEquals(false, lunch["is_half"].bool)
        assertEquals(0, lunch["addon_ids"].items.size)
        assertEquals(2, lunch["quantity"].long)
        val full = lines[1]
        assertEquals(listOf("menu_item_id", "business_lunch_id", "excluded_item_ids", "is_half", "addon_ids", "quantity", "notes"), full.keys)
        assertEquals(0, full["excluded_item_ids"].items.size)
        assertEquals("Çay sonra", full["notes"].str)
        assertEquals(11, lines[2]["menu_item_id"].long)
        assertFalse(lines[2].has("business_lunch_id"))
    }

    @Test
    fun duplicate_after_offline_keeps_lunch_lines_added_later() = runTest {
        var offline = true
        val engine = MockEngine { _ ->
            if (offline) throw Exception("connection reset")
            respond("""{"duplicate":true,"order":{"id":70,"token_no":1}}""", HttpStatusCode.OK, json)
        }
        val orders = WaiterOrders(ApiClient("https://alfapos.app", engine))
        val cart = WaiterCart()
        cart.open(3)
        cart.addLunch(NAHAR, excluded = listOf(16))

        assertFailsWith<Offline> { cart.send(orders) }
        // Xətadan sonra: eyni dəst bir də, başqa tərkibli dəst və plov
        cart.addLunch(NAHAR, excluded = listOf(16))
        cart.addLunch(NAHAR)
        cart.add(MenuItem(11, "Plov", 800, 1))
        offline = false
        assertEquals(SentOrder(70, duplicate = true), cart.send(orders))

        // Server yalnız ilk dəsti qəbul edib: qalanlar səbətdə qalır
        assertEquals(
            listOf(Triple(5L, listOf(16L), 1), Triple(5L, emptyList(), 1), Triple(null, emptyList(), 1)),
            cart.lines.map { Triple(it.lunch?.id, it.excluded, it.quantity) },
        )
        assertEquals(11L, cart.lines[2].menuItemId)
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
    fun move_item_posts_target_and_quantity() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"message":"Köçürüldü.","to_table_id":7,"slip_url":"https://alfapos.app/dashboard/orders/transfer-slip?ids=44"}""" })
        val moved = orders.moveItem(itemId = 5, toTableId = 7, quantity = 2)
        assertEquals("Köçürüldü.", moved.message)
        assertEquals("ids=44", moved.slipQuery)
        val sent = request!!
        assertEquals(HttpMethod.Post, sent.method)
        assertEquals("/dashboard/orders/items/5/move", sent.url.encodedPath)
        assertEquals(7, body(sent)["to_table_id"].long)
        assertEquals(2, body(sent)["quantity"].long)
    }

    @Test
    fun transfer_posts_both_tables() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"message":"Masa 3 → Masa 7 köçürüldü.","to_table_id":7}""" })
        val moved = orders.transfer(fromTableId = 3, toTableId = 7)
        assertEquals("Masa 3 → Masa 7 köçürüldü.", moved.message)
        assertEquals(null, moved.slipQuery)
        val sent = request!!
        assertEquals(HttpMethod.Post, sent.method)
        assertEquals("/dashboard/orders/transfer", sent.url.encodedPath)
        assertEquals(3, body(sent)["from_table_id"].long)
        assertEquals(7, body(sent)["to_table_id"].long)
    }

    @Test
    fun calls_parse_pending_waiter_calls() = runTest {
        var path = ""
        val orders = WaiterOrders(api { path = it.url.encodedPath; CALLS })
        val calls = orders.calls()
        assertEquals("/dashboard/waiter-calls", path)
        assertEquals(listOf(WaiterCall("a1b2", 3, "Masa 3", "Zal", "12:40", 2)), calls)
    }

    @Test
    fun ack_posts_call_ids() = runTest {
        var request: HttpRequestData? = null
        val orders = WaiterOrders(api { request = it; """{"message":"Bağlandı."}""" })
        orders.ack(listOf("a1b2", "c3d4"))
        val sent = request!!
        assertEquals(HttpMethod.Post, sent.method)
        assertEquals("/dashboard/waiter-calls/ack", sent.url.encodedPath)
        // Server çağırışın id-sini sətir kimi yoxlayır (WaiterCallController: ids.* string)
        assertEquals(listOf("a1b2", "c3d4"), body(sent)["ids"].items.map { it.str })
    }

    @Test
    fun reservations_of_a_day_in_local_time() = runTest {
        var url = ""
        val orders = WaiterOrders(api { url = it.url.encodedPath + "?" + it.url.encodedQuery; RESERVATIONS }, offsetMinutes = { 240 })
        val day = orders.reservationDay("2026-11-17")
        assertEquals("/dashboard/reservations?date=2026-11-17", url)
        // Server UTC verir: Bakı (+4) vaxtı ilə 15:30 → 19:30
        assertEquals(
            Reservation(9, "Nigar", "+994501112233", 3, "Zal · Masa 3", "2026-11-17", "19:30", 4, "booked", "Ad günü"),
            day.reservations[0],
        )
        assertEquals("masa seçilməyib", day.reservations[1].tableLabel)
        assertEquals(listOf(ReservationTable(3, "Zal · Masa 3", 2, listOf(Booking(9, "2026-11-17", "19:30", "Nigar")))), day.tables)
        assertEquals(day.reservations, orders.reservations("2026-11-17"))
    }

    @Test
    fun save_reservation_posts_the_kassa_form() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val orders = WaiterOrders(api { requests += it; """{"ok":true,"message":"Rezerv əlavə edildi."}""" })
        val draft = ReservationDraft("  Nigar ", " ", 3, "2026-11-17", "19:30", 4, "booked", "")
        assertEquals("Rezerv əlavə edildi.", orders.saveReservation(null, draft))
        orders.saveReservation(9, draft.copy(status = "arrived"))
        assertEquals(HttpMethod.Post, requests[0].method)
        assertEquals("/dashboard/reservations", requests[0].url.encodedPath)
        val b = body(requests[0])
        assertEquals("Nigar", b["customer_name"].str)
        assertTrue(b["phone"].isNull)
        assertEquals(3, b["store_table_id"].long)
        assertEquals("2026-11-17 19:30", b["reserved_at"].str)
        assertEquals(4, b["people"].long)
        assertEquals("booked", b["status"].str)
        assertTrue(b["notes"].isNull)
        assertEquals(HttpMethod.Put, requests[1].method)
        assertEquals("/dashboard/reservations/9", requests[1].url.encodedPath)
        assertEquals("arrived", body(requests[1])["status"].str)
    }

    @Test
    fun dates_shift_across_months_and_years() {
        assertEquals("2027-01-01", Dates.shift("2026-12-31", 1))
        assertEquals("2024-02-29", Dates.shift("2024-03-01", -1))
        assertEquals("2026-11-17" to "19:30", Dates.local("2026-11-17T15:30:00.000000Z") { 240 })
        assertEquals("2026-11-18" to "01:15", Dates.local("2026-11-17T21:15:00Z") { 240 })
        assertNull(Dates.local("bad") { 0 })
        assertEquals("Bu gün", Dates.title("2026-11-17", "2026-11-17"))
        assertEquals("Sabah", Dates.title("2026-11-18", "2026-11-17"))
        assertEquals("20.11.2026", Dates.title("2026-11-20", "2026-11-17"))
    }

    companion object {
        val CALLS = """{"calls":[{"id":"a1b2","table_id":3,"table":"Zal · Masa 3","title":"Masa 3","floor":"Zal","time":"12:40","minutes":2}]}"""

        val RESERVATIONS = """
            {"view":"reservations.index","data":{
              "reservations":{"current_page":1,"last_page":1,"data":[
                {"id":9,"customer_name":"Nigar","phone":"+994501112233","store_table_id":3,"reserved_at":"2026-11-17T15:30:00.000000Z","people":4,"status":"booked","notes":"Ad günü",
                 "table":{"id":3,"title":"Masa 3","floor":"Zal"}},
                {"id":10,"customer_name":"Elvin","phone":null,"store_table_id":null,"reserved_at":"2026-11-17T16:00:00.000000Z","people":2,"status":"cancelled","notes":null,"table":null}
              ]},
              "plan":[{"id":3,"title":"Masa 3","floor":"Zal","label":"Zal · Masa 3","seats":2,"x":null,"y":null,
                "reservations":[{"id":9,"date":"2026-11-17","time":"19:30","name":"Nigar","today":true,"day":"17.11"}]}]
            }}
        """.trimIndent()

        val KABAB = MenuItem(
            20, "Kabab", 1000, 1, halfPrice = 600,
            variants = listOf(Option(201, "Adi", 1000), Option(202, "Böyük", 1600)),
            addons = listOf(Option(301, "Sous", 100), Option(302, "Pendir", 150)),
        )

        val NAHAR = Lunch(
            5, "Günün naharı", 1200, "12:00", "15:00",
            listOf(LunchDish(11, "Plov", 800), LunchDish(16, "Mərci", 300), LunchDish(15, "Çay", 250)),
        )
        val SEHER = Lunch(6, "Səhər dəsti", 700, "08:00", "11:00", listOf(LunchDish(17, "Omlet", 500), LunchDish(15, "Çay", 250)))
        val DEST = Lunch(7, "Ailə dəsti", 3000, null, null, listOf(LunchDish(11, "Plov", 800)))

        val BOOTSTRAP_LUNCH = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"]},
             "meta":{"modules":["business_lunch","tables"]},
             "items":[],"categories":[],"tables":[],
             "lunches":[
               {"id":5,"title":"Günün naharı","description":null,"price":12,"from":"12:00","until":"15:00","items":["Plov","Mərci","Çay"],
                "dishes":[{"id":11,"title":"Plov","price":8,"tax_rate":18,"tax_type":"inclusive"},
                          {"id":16,"title":"Mərci","price":3,"tax_rate":18,"tax_type":"inclusive"},
                          {"id":15,"title":"Çay","price":2.5,"tax_rate":0,"tax_type":"exclusive"}]},
               {"id":6,"title":"Səhər dəsti","price":"7.00","from":"08:00","until":"11:00",
                "dishes":[{"id":17,"title":"Omlet","price":5},{"id":15,"title":"Çay","price":2.5}]},
               {"id":7,"title":"Ailə dəsti","price":30,"from":null,"until":null,"dishes":[{"id":11,"title":"Plov","price":8}]}
             ]}
        """.trimIndent()

        val BOOTSTRAP_OPTIONS = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"]},
             "hourly":{"firstHour":5,"nextHour":3},
             "items":[{"id":20,"title":"Kabab","price":10,"half_price":6,"category_id":1,"enabled":true,"stock":null,"out_ingredients":[],
               "variants":[{"id":201,"title":"Adi","price":10},{"id":202,"title":"Böyük","price":16}],
               "addons":[{"id":301,"title":"Sous","price":1},{"id":302,"title":"Pendir","price":1.5}]}],
             "categories":[],"tables":[]}
        """.trimIndent()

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
