package app.alfapos.shared.print

import android.graphics.Bitmap
import android.graphics.Color
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.J
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.waiter.Board
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Çap: sənədlərin şəkli (Azərbaycan hərfləri), ESC/POS baytları TCP ilə, avtomatik mətbəx çeki qaydası. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PrinterTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = ConnectionStore(MemoryStore())
    private val printerStore = MemoryStore()
    private val printers = PrinterAddresses(printerStore)
    private var bootstrap = BOOTSTRAP
    private var board = BOARD
    private var sendResponse = SEND_RESPONSE
    private val requests = Collections.synchronizedList(mutableListOf<String>())

    private val engine = MockEngine { request ->
        requests += request.url.encodedPath + (request.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: "")
        when (request.url.encodedPath) {
            "/native/login" -> respond("""{"user":{"id":7,"name":"Aysel"}}""", HttpStatusCode.OK, json)
            "/native/bootstrap" -> respond(bootstrap, HttpStatusCode.OK, json)
            "/dashboard/orders/board" -> respond(board, HttpStatusCode.OK, json)
            "/dashboard/pos/orders" -> respond(sendResponse, HttpStatusCode.OK, json)
            "/native/orders/90/kitchen" -> respond(KITCHEN, HttpStatusCode.OK, json)
            "/native/transfer-slip" -> respond(TRANSFER, HttpStatusCode.OK, json)
            "/dashboard/orders/items/1/move" -> {
                (request.body as TextContent).text
                respond(
                    """{"message":"Köçürüldü.","slip_url":"https://alfapos.app/dashboard/orders/transfer-slip?ids=44"}""",
                    HttpStatusCode.OK, json,
                )
            }
            else -> respond("""{"message":"?"}""", HttpStatusCode.NotFound, json)
        }
    }

    /** Printerin yerinə: nəyin hara çap olunduğunu yazır, istəsək xəta atır. */
    private class FakePrinter(@Volatile var fail: String? = null) : DocPrinter {
        val printed = Collections.synchronizedList(mutableListOf<Pair<String, PrintDoc>>())

        override suspend fun print(address: String, doc: PrintDoc) {
            fail?.let { throw PrintFailed(it) }
            printed += address to doc
        }
    }

    private val settings = PrintSettings.from(J.parse(BOOTSTRAP))

    private fun kitchenDoc(): PrintDoc.Kitchen {
        val ticket = KitchenTicket.from(J.parse(KITCHEN))
        return PrintDoc.Kitchen(settings, ticket, ticket.slips.first())
    }

    /** Sənədin şəkli: baxmaq üçün build/receipts-ə yazılır (repoya düşmür). */
    private fun render(doc: PrintDoc, name: String): Bitmap {
        val bitmap = Raster.render(doc.receipt())
        val dir = File("build/receipts").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun darkPixels(bitmap: Bitmap, top: Int = 0, bottom: Int = bitmap.height): Int {
        var dark = 0
        val row = IntArray(bitmap.width)
        for (y in top until bottom) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            dark += row.count { Color.red(it) < 128 }
        }
        return dark
    }

    @Test
    fun kitchen_doc_renders_azerbaijani_letters() {
        val doc = kitchenDoc()
        val lines = doc.receipt().text()
        assertTrue(lines.any { it.contains("BAR ÇEKİ") })
        assertTrue(lines.any { it.contains("2 x Çay (Böyük)") })
        assertTrue(lines.any { it.contains("* şəkərsiz") })
        assertTrue(lines.any { it.contains("ƏLAVƏ SİFARİŞ") })

        val bitmap = render(doc, "kitchen")
        assertEquals(576, bitmap.width)
        // Mətbəx çekinin minimum hündürlüyü: 100 mm × 8 nöqtə
        assertTrue(bitmap.height >= 800)
        assertTrue("çek boşdur", darkPixels(bitmap) > 2_000)

        // Təkcə "əğşçöüı" sətri də mürəkkəb verir: hərflər kod səhifəsindən asılı deyil, şəkil kimi çəkilir
        val letters = Raster.render(Receipt(48).line("əğşçöüı ƏĞŞÇÖÜİ"))
        assertTrue(darkPixels(letters) > 200)
    }

    @Test
    fun check_and_transfer_docs_render() {
        val bill = Board.from(J.parse(BOARD)).billForTable(3)
        assertNotNull("masanın hesabı tapılmadı", bill)
        val check = PrintDoc.Check(settings, bill!!, "27.11.2026 14:05")
        val lines = check.receipt().text()
        assertTrue(lines.any { it.contains("HESAB") })
        assertTrue(lines.any { it.startsWith("Plov (Böyük)") && it.endsWith("16.00") })
        assertFalse("ödənilmiş sifariş çekə düşmür", lines.any { it.contains("Dolma") })
        assertFalse("ləğv olunan məhsul çekə düşmür", lines.any { it.contains("Kompot") })
        assertTrue(lines.any { it.startsWith("Abunə haqqı") && it.endsWith("5.00") })
        assertTrue(lines.any { it.startsWith("CƏMİ") && it.endsWith("23.50") })
        assertTrue(lines.any { it.contains("Ödəniş edilməyib") })
        assertEquals(576, render(check, "check").width)

        val slip = PrintDoc.Transfer(settings, TransferInfo.from(J.parse(TRANSFER)))
        val slipLines = slip.receipt().text()
        assertTrue(slipLines.any { it.contains("MASA KÖÇÜRÜLDÜ") })
        assertTrue(slipLines.any { it.contains("Yeməkləri Masa 1 masasına verin") })
        assertTrue(darkPixels(render(slip, "transfer")) > 1_000)
    }

    @Test
    fun prints_to_local_socket() {
        ServerSocket(0).use { server ->
            var received = ByteArray(0)
            val reader = thread { server.accept().use { received = it.getInputStream().readBytes() } }
            runBlocking { receiptPrinter().print("127.0.0.1:${server.localPort}", kitchenDoc()) }
            reader.join(10_000)

            assertTrue("bayt gəlmədi", received.size > 1_000)
            // ESC @ — printerin sıfırlanması
            assertEquals(listOf<Byte>(27, 64), received.take(2))
            // GS v 0: 576 nöqtə = 72 bayt sətir
            assertTrue(received.toList().windowed(6).any { it == listOf<Byte>(29, 118, 48, 0, 72, 0) })
            // Sonda kəsmə (GS V B 0)
            assertEquals(listOf<Byte>(29, 86, 66, 0), received.takeLast(4))
        }
    }

    @Test
    fun unreachable_printer_fails_with_message() {
        val port = ServerSocket(0).use { it.localPort }
        val error = runCatching { runBlocking { receiptPrinter().print("127.0.0.1:$port", kitchenDoc()) } }.exceptionOrNull()
        assertTrue(error is PrintFailed)
        assertTrue(error!!.message!!.startsWith("Printerə çatmaq olmadı (127.0.0.1:$port)"))
        val blank = runCatching { runBlocking { receiptPrinter().print(" ", kitchenDoc()) } }.exceptionOrNull()
        assertEquals("Printer təyin olunmayıb.", blank?.message)
    }

    @Test
    fun printer_addresses_fall_back_like_kassa() {
        assertEquals("", printers.kitchen(5))
        printers.receipt = " 192.168.1.50 "
        assertEquals("192.168.1.50", printerStore.get("printer.receipt"))
        assertEquals("192.168.1.50", printers.kitchen(null))
        printers.setKitchen(null, "192.168.1.51")
        assertEquals("192.168.1.51", printers.kitchen(5))
        printers.setKitchen(5, "192.168.1.55:9101")
        assertEquals("192.168.1.55:9101", printerStore.get("printer.kitchen.5"))
        assertEquals("192.168.1.55:9101", printers.kitchen(5))
        assertEquals("192.168.1.51", printers.kitchen(6))
        assertEquals("192.168.1.55" to 9101, PrinterAddresses.parse("192.168.1.55:9101"))
        assertEquals("192.168.1.50" to 9100, PrinterAddresses.parse("192.168.1.50"))
        assertNull(PrinterAddresses.parse("  "))
    }

    private suspend fun loggedIn(printer: DocPrinter): WaiterState {
        store.save(Connection("https://alfapos.app", "K1", "Dükan", false))
        val state = WaiterState(WaiterAuth(store, { ApiClient(it, engine) }), store, printers = printers, printer = printer)
        state.login("1234")
        state.refreshTables()
        assertEquals(WaiterScreen.Tables, state.screen)
        return state
    }

    private suspend fun sendPlov(state: WaiterState) {
        state.openTable(state.tables.first { it.id == 1L })
        state.cart.add(state.menu.items.first())
        state.send()
        state.awaitPrinting()
    }

    @Test
    fun no_kitchen_print_when_auto_print_off() = runTest {
        bootstrap = BOOTSTRAP.replace("\"autoPrintKot\":true", "\"autoPrintKot\":false")
        printers.setKitchen(null, "10.0.0.9")
        val printer = FakePrinter()
        val state = loggedIn(printer)
        sendPlov(state)

        assertEquals(WaiterScreen.Tables, state.screen)
        assertTrue(printer.printed.isEmpty())
        assertTrue(requests.none { it.contains("/kitchen") })
    }

    @Test
    fun auto_print_sends_each_department_to_its_printer() = runTest {
        printers.setKitchen(null, "10.0.0.9")
        printers.setKitchen(5, "10.0.0.5")
        val printer = FakePrinter()
        val state = loggedIn(printer)
        sendPlov(state)

        assertTrue(requests.contains("/native/orders/90/kitchen?departments=5%2C0") || requests.contains("/native/orders/90/kitchen?departments=5,0"))
        assertEquals(listOf("10.0.0.5", "10.0.0.9"), printer.printed.map { it.first })
        assertEquals(listOf("BAR ÇEKİ", "MƏTBƏX ÇEKİ (KOT)"), printer.printed.map { (it.second as PrintDoc.Kitchen).slip.title })
        assertNull(state.printError)
    }

    @Test
    fun no_printer_configured_warns_but_order_is_sent() = runTest {
        val printer = FakePrinter()
        val state = loggedIn(printer)
        sendPlov(state)

        // Kassada çap olunan şöbələri yalnız göndərən cihaz çap edir: printer yoxdursa xəbərdarlıq (kassa kimi)
        assertEquals(WaiterScreen.Tables, state.screen)
        assertTrue(state.cart.lines.isEmpty())
        assertEquals("Masa 1: sifariş mətbəxə getdi", state.notice)
        assertNull(state.error)
        assertTrue(printer.printed.isEmpty())
        assertEquals(NO_KITCHEN_PRINTER, state.printError)
    }

    @Test
    fun department_without_printer_warns_while_others_print() = runTest {
        printers.setKitchen(5, "10.0.0.5")
        val printer = FakePrinter()
        val state = loggedIn(printer)
        sendPlov(state)

        assertEquals(listOf("10.0.0.5"), printer.printed.map { it.first })
        assertEquals(NO_KITCHEN_PRINTER, state.printError)
    }

    @Test
    fun move_without_printer_warns_about_transfer_slip() = runTest {
        val printer = FakePrinter()
        val state = loggedIn(printer)
        state.openTable(state.tables.first { it.id == 3L })
        state.loadOrder(state.tables.first { it.id == 3L })
        state.startMoveItem(state.detail!!.lines.first { it.id == 1L }, 1)
        state.tapTable(state.tables.first { it.id == 1L })
        state.awaitPrinting()

        assertEquals("Köçürüldü.", state.notice)
        assertTrue(printer.printed.isEmpty())
        assertEquals("Köçürmə çeki çap olunmadı: printer təyin olunmayıb (Masalar → ⋮ → Printerlər)", state.printError)
    }

    @Test
    fun later_print_does_not_wipe_unseen_failure() = runTest {
        printers.receipt = "10.0.0.1"
        val printer = FakePrinter(fail = "Printerə çatmaq olmadı (10.0.0.1:9100): timeout")
        val state = loggedIn(printer)
        sendPlov(state)
        val failure = "Mətbəx çeki: Printerə çatmaq olmadı (10.0.0.1:9100): timeout"
        assertEquals(failure, state.printError)

        // Başqa çap (hesab çeki) alınsa da görülməmiş mətbəx xətası qalır
        printer.fail = null
        state.printCheck(state.tables.first { it.id == 3L })
        state.awaitPrinting()
        assertEquals(1, printer.printed.size)
        assertEquals(failure, state.printError)

        // Bağlananda itir
        state.dismissPrintError()
        assertNull(state.printError)

        // Eyni növ çap alınanda öz xətası silinir
        printer.fail = "x"
        sendPlov(state)
        assertEquals("Mətbəx çeki: x", state.printError)
        printer.fail = null
        sendPlov(state)
        assertNull(state.printError)
    }

    @Test
    fun kitchen_print_failure_keeps_order_and_shows_banner() = runTest {
        printers.receipt = "10.0.0.1"
        val printer = FakePrinter(fail = "Printerə çatmaq olmadı (10.0.0.1:9100): timeout")
        val state = loggedIn(printer)
        sendPlov(state)

        assertEquals(WaiterScreen.Tables, state.screen)
        assertTrue(state.cart.lines.isEmpty())
        assertEquals("Masa 1: sifariş mətbəxə getdi", state.notice)
        assertNull(state.error)
        assertEquals("Mətbəx çeki: Printerə çatmaq olmadı (10.0.0.1:9100): timeout", state.printError)
    }

    @Test
    fun move_prints_transfer_slip_to_kitchen_printer() = runTest {
        printers.setKitchen(null, "10.0.0.9")
        val printer = FakePrinter()
        val state = loggedIn(printer)
        state.openTable(state.tables.first { it.id == 3L })
        state.loadOrder(state.tables.first { it.id == 3L })
        state.startMoveItem(state.detail!!.lines.first { it.id == 1L }, 1)
        state.tapTable(state.tables.first { it.id == 1L })
        state.awaitPrinting()

        assertEquals("Köçürüldü.", state.notice)
        assertTrue(requests.contains("/native/transfer-slip?ids=44"))
        assertEquals("10.0.0.9", printer.printed.single().first)
        assertTrue(printer.printed.single().second is PrintDoc.Transfer)
    }

    @Test
    fun check_button_prints_table_bill_to_receipt_printer() = runTest {
        val printer = FakePrinter()
        val state = loggedIn(printer)
        val table = state.tables.first { it.id == 3L }
        state.openTable(table)
        state.printCheck(table)
        state.awaitPrinting()
        assertEquals("Qəbz printeri təyin olunmayıb: Masalar → ⋮ → Printerlər.", state.printError)
        assertTrue(printer.printed.isEmpty())

        printers.receipt = "10.0.0.1"
        state.printCheck(table)
        state.awaitPrinting()
        assertNull(state.printError)
        val (address, doc) = printer.printed.single()
        assertEquals("10.0.0.1", address)
        assertEquals("Masa 3", (doc as PrintDoc.Check).bill.title)
        assertEquals(2350L, doc.bill.due)
    }

    companion object {
        const val NO_KITCHEN_PRINTER = "Mətbəx çeki çap olunmadı: printer təyin olunmayıb (Masalar → ⋮ → Printerlər)"

        val BOOTSTRAP = """
            {"user":{"id":7,"name":"Aysel","scopes":["ORDERS"],"is_admin":false},
             "shop":{"name":"Dükan","address":"Bakı, Nizami küç. 5","phone":"+994125551122"},
             "autoPrintKot":true,
             "print":{"paper_width":80,"header":"Şirin Dükan","footer":"Təşəkkür edirik!","show_store_details":true,"kitchen_min_height":100},
             "departments":[{"id":5,"name":"Bar","print_at":"pos"},{"id":6,"name":"Mətbəx","print_at":"pos"},{"id":7,"name":"Qəlyan","print_at":"none"}],
             "items":[{"id":11,"title":"Plov","price":"8.00","category_id":1,"enabled":true,"stock":null,"out_ingredients":[]}],
             "categories":[{"id":1,"title":"İsti yeməklər"}],
             "tables":[{"id":1,"title":"Masa 1","floor":"Zal","seats":4},{"id":3,"title":"Masa 3","floor":"Zal","seats":2}]}
        """.trimIndent()

        const val SEND_RESPONSE = """{"order":{"id":90,"token_no":17},"print_departments":[{"id":5,"name":"Bar"},{"id":null,"name":"Mətbəx"}]}"""

        val BOARD = """
            [{"key":"t3","title":"Masa 3","floor":"Zal","is_table":true,"unpaid_ids":[41,42],"due":"23.50","deposit_topup":0,
              "hourly":{"guests":1,"minutes":65,"since":"12:00","amount":5},
              "orders":[
                {"id":40,"time":"12:00","waiter":"Aysel","payment_status":"paid","items":[{"id":9,"title":"Dolma","qty":1,"price":6.5,"total":6.5,"status":"served"}]},
                {"id":41,"time":"12:40","waiter":"Aysel","payment_status":"pending","items":[
                  {"id":1,"title":"Plov","variant":"Böyük","qty":2,"price":8,"total":16,"status":"preparing","status_label":"Hazırlanır"},
                  {"id":3,"title":"Kompot","qty":1,"price":3,"total":3,"status":"cancelled"}]},
                {"id":42,"time":"12:55","waiter":"Aysel","payment_status":"pending","items":[{"id":2,"title":"Çay","qty":1,"price":2.5,"total":2.5,"status":"created","gift":false}]}
              ]}]
        """.trimIndent()

        val KITCHEN = """
            {"shop":"Dükan","token":17,"place":"Zalda · Zal · Masa 1","time":"27.11.2026 13:05 · Aysel","is_addition":true,"previous":"#16",
             "transferred":null,"notes":"Tez olsun, qonaqlar gözləyir","show_prices":false,
             "slips":[
               {"department_id":5,"title":"BAR ÇEKİ","groups":[{"name":"Bar","items":[{"qty":2,"title":"Çay","variant":"Böyük","addons":"Limon, Nanə","notes":"şəkərsiz","total":5}]}]},
               {"department_id":null,"title":"MƏTBƏX ÇEKİ (KOT)","groups":[
                 {"name":"Bar","items":[{"qty":2,"title":"Çay","variant":"Böyük","addons":null,"notes":null,"total":5}]},
                 {"name":"Mətbəx","items":[{"qty":1,"title":"Qutab (göyərti)","variant":null,"addons":"Sumaq","notes":null,"total":3}]}]}
             ]}
        """.trimIndent()

        val TRANSFER = """
            {"from":"Zal · Masa 3","to":"Zal · Masa 1","to_title":"Masa 1","at":"27.11.2026 13:20","by":"Aysel",
             "orders":[{"token_no":16,"time":"12:40","items":[{"qty":1,"title":"Plov","variant":"Böyük"}]}]}
        """.trimIndent()
    }
}
