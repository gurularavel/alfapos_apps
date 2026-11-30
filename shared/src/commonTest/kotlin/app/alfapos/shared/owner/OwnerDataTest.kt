package app.alfapos.shared.owner

import app.alfapos.shared.owner.ui.PeriodModel
import app.alfapos.shared.waiter.Dates
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnerDataTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val seen = mutableListOf<HttpRequestData>()

    private val data = OwnerData(
        OwnerAuth.client(
            MockEngine { request ->
                seen += request
                val body = when (request.url.encodedPath) {
                    "/dashboard/reports" -> REPORTS
                    "/dashboard/reports/sales-by-day" -> REPORT
                    "/dashboard/inventory" -> inventory(request.url.parameters["status"], request.url.parameters["page"])
                    "/dashboard/returns" -> RETURNS
                    "/dashboard/invoices" -> INVOICES
                    "/dashboard/invoices/7/receipt" -> RECEIPT
                    else -> """{"view":"x","data":{}}"""
                }
                respond(body, HttpStatusCode.OK, json)
            },
        ),
    )

    @Test
    fun reports_list_keeps_groups_in_server_order() = runTest {
        val links = data.reports()
        assertEquals(listOf("sales-summary", "sales-by-day", "low-stock"), links.map { it.slug })
        assertEquals(ReportLink("sales-by-day", "Satış", "Günlər üzrə satış", "Hər gün üçün çek sayı."), links[1])
        assertEquals("Anbar", links[2].group)
    }

    @Test
    fun report_table_parses_columns_rows_and_total() = runTest {
        val table = data.report("sales-by-day", "2026-11-01", "2026-11-27", 2)

        val request = seen.single()
        assertEquals("/dashboard/reports/sales-by-day", request.url.encodedPath)
        assertEquals("2026-11-01", request.url.parameters["from"])
        assertEquals("2026-11-27", request.url.parameters["to"])
        assertEquals("2", request.url.parameters["branch_id"])
        assertEquals("Günlər üzrə satış", table.title)
        assertEquals("Hər gün üçün çek sayı.", table.description)
        assertEquals(listOf("Tarix", "Çek", "Gəlir"), table.columns)
        assertEquals(listOf(listOf("26.11.2026", "12", "450.00 ₼"), listOf("27.11.2026", "8", "300.50 ₼")), table.rows)
        assertEquals(listOf("Cəmi", "20", "750.50 ₼"), table.total)
        assertEquals(listOf(Branch(1, "Mərkəz"), Branch(2, "Gənclik")), table.branches)
        assertEquals("2026-11-01", table.from)
        assertEquals("2026-11-27", table.to)
    }

    @Test
    fun report_without_branch_or_summary() = runTest {
        val table = data.report("sales-by-day", "2026-11-27", "2026-11-27", null)
        assertNull(seen.single().url.parameters["branch_id"])
        assertTrue(table.total != null)

        val empty = OwnerData(
            OwnerAuth.client(MockEngine { respond("""{"view":"reports.show","data":{"meta":["A","B","C"],"columns":["X"],"rows":[],"summary":null,"branches":[]}}""", HttpStatusCode.OK, json) }),
        ).report("low-stock", "2026-11-27", "2026-11-27", null)
        assertNull(empty.total)
        assertTrue(empty.rows.isEmpty())
    }

    @Test
    fun stock_puts_low_items_first() = runTest {
        val list = data.stock()

        // Bitənlər və az qalanlar süzgəclə, sonra ümumi siyahının yalnız 1-ci səhifəsi
        assertEquals(listOf("out" to "1", "low" to "1", null to "1"), seen.map { it.url.parameters["status"] to it.url.parameters["page"] })
        val rows = list.items
        assertEquals(listOf("Süd", "Un", "Yağ", "Qəhvə"), rows.map { it.title })
        assertEquals(listOf(true, true, true, false), rows.map { it.low })
        // Kartlar serverin stats-ından
        assertEquals(StockStats(all = 5, low = 2, out = 1, valueCents = 33500, unpriced = 1), list.stats)
        assertTrue(list.hasMore)
        val flour = rows[1]
        assertEquals("2.5", flour.quantity)
        assertEquals("5", flour.min)
        assertEquals("kq", flour.unit)
        assertEquals("Aqro MMC", flour.supplier)
        assertEquals("+994501112233", flour.supplierPhone)
        assertEquals(1500L, flour.valueCents)
        assertTrue(rows[0].out)
        assertFalse(rows[1].out)
        assertEquals(null, rows[0].valueCents)
    }

    @Test
    fun stock_pages_the_rest_lazily_without_duplicates() = runTest {
        val first = data.stock()
        seen.clear()
        val more = data.stockMore(first)

        assertEquals(listOf<String?>("2"), seen.map { it.url.parameters["page"] })
        assertEquals(listOf("Süd", "Un", "Yağ", "Qəhvə", "Şəkər"), more.items.map { it.title })
        assertFalse(more.hasMore)
        seen.clear()
        assertEquals(more, data.stockMore(more))
        assertTrue(seen.isEmpty())
    }

    @Test
    fun stock_search_goes_to_the_server() = runTest {
        data.stock("qəh və")
        assertEquals(setOf("qəh və"), seen.map { it.url.parameters["q"] }.toSet())
    }

    @Test
    fun returns_parse_stats_and_rows() = runTest {
        val list = data.returns("2026-11-27", "2026-11-27")

        val request = seen.single()
        assertEquals("2026-11-27", request.url.parameters["from"])
        assertEquals("2026-11-27", request.url.parameters["to"])
        assertEquals(1, list.stats.voids)
        assertEquals(800L, list.stats.voidCents)
        assertEquals(1, list.stats.refunds)
        assertEquals(1250L, list.stats.refundCents)
        assertEquals(300L, list.stats.wasteCents)
        assertEquals(1, list.stats.afterBill)
        val first = list.rows.first()
        assertEquals("2 × Plov", first.item)
        assertEquals(true, first.refund)
        assertEquals(true, first.afterBill)
        assertEquals("#12 · Masa 3", first.order)
        assertEquals("Keyfiyyət (soyuq, bişməyib, dad)", first.reason)
        assertEquals("soyuq idi", first.note)
        assertEquals("Aysel", first.orderCreator)
        assertEquals("Kamran", first.requester)
        assertEquals("Rəşad", first.approver)
        assertEquals("Stoka qayıtdı", first.stock)
        assertEquals("Digər", list.rows[1].reason)
        assertEquals("İsraf", list.rows[1].stock)
    }

    @Test
    fun invoices_are_paged() = runTest {
        val page = data.invoices(2)

        assertEquals("2", seen.single().url.parameters["page"])
        assertEquals(2, page.page)
        assertEquals(3, page.lastPage)
        assertEquals(51L, page.total)
        assertTrue(page.hasMore)
        val invoice = page.items.first()
        assertEquals(7L, invoice.id)
        assertEquals("INV-0007", invoice.number)
        assertEquals("#12, #13", invoice.tokens)
        assertEquals("Elvin", invoice.customer)
        assertEquals("Nağd", invoice.payment)
        assertEquals(4550L, invoice.totalCents)
        assertEquals(500L, invoice.refundedCents)
        assertTrue(invoice.paid)
        assertEquals("Gəlmə müştəri", page.items[1].customer)
        assertFalse(page.items[1].paid)
    }

    @Test
    fun invoice_detail_does_not_count_a_print() = runTest {
        val invoice = data.invoice(7)

        val request = seen.single()
        // native/invoices/{id} çap sayını artırır ("NÜSXƏ"); sahib yalnız baxır
        assertEquals("/dashboard/invoices/7/receipt", request.url.encodedPath)
        assertEquals("1", request.url.parameters["noprint"])
        assertEquals("INV-0007", invoice.number)
        assertEquals("Masa 3", invoice.table)
        assertEquals("Kamran", invoice.cashier)
        assertEquals("Nağd", invoice.payment)
        assertEquals(listOf(InvoiceLine("2 × Plov (Böyük)", 2400L, false), InvoiceLine("1 × Çay", 0L, true)), invoice.lines)
        assertEquals(4000L, invoice.subTotalCents)
        assertEquals(200L, invoice.discountCents)
        assertEquals(400L, invoice.serviceCents)
        assertEquals(4550L, invoice.totalCents)
        assertEquals(500L, invoice.refundedCents)
    }

    @Test
    fun owner_data_only_uses_get() = runTest {
        data.reports()
        data.report("sales-by-day", "2026-11-01", "2026-11-27", null)
        data.stock()
        data.returns("2026-11-27", "2026-11-27")
        data.invoices(1)
        data.invoice(7)

        assertEquals(8, seen.size)
        assertEquals(setOf("GET"), seen.map { it.method.value }.toSet())
    }

    @Test
    fun period_preset_is_recomputed_after_midnight() {
        var today = "2026-11-27"
        val period = PeriodModel { today }
        period.choose(Period.Week)
        assertEquals("2026-11-23" to "2026-11-27", period.from to period.to)
        today = "2026-11-28"
        period.refresh()
        assertEquals("2026-11-23" to "2026-11-28", period.from to period.to)
        period.choose(Period.Today)
        today = "2026-11-29"
        // Seçilmiş çipə yenidən toxunmaq da yeniləyir
        period.choose(Period.Today)
        assertEquals("2026-11-29" to "2026-11-29", period.from to period.to)
        // Öz tarixi yerində qalır
        period.choose(Period.Custom)
        period.stepFrom(-2)
        today = "2026-11-30"
        period.refresh()
        assertEquals("2026-11-27" to "2026-11-29", period.from to period.to)
    }

    @Test
    fun period_presets() {
        // 2026-11-27 cümə günüdür
        assertEquals("2026-11-23", Dates.weekStart("2026-11-27"))
        assertEquals("2026-11-23", Dates.weekStart("2026-11-23"))
        assertEquals("2026-11-23", Dates.weekStart("2026-11-29"))
        assertEquals("2026-11-01", Dates.monthStart("2026-11-27"))
        assertEquals("2026-11-27" to "2026-11-27", Period.Today.range("2026-11-27"))
        assertEquals("2026-11-26" to "2026-11-26", Period.Yesterday.range("2026-11-27"))
        assertEquals("2026-11-23" to "2026-11-27", Period.Week.range("2026-11-27"))
        assertEquals("2026-11-01" to "2026-11-27", Period.Month.range("2026-11-27"))
        assertEquals("2026-10-01" to "2026-10-31", Period.LastMonth.range("2026-11-27"))
        assertEquals("2025-12-01" to "2025-12-31", Period.LastMonth.range("2026-01-15"))
        assertEquals("2026-01-01" to "2026-11-27", Period.Year.range("2026-11-27"))
        assertEquals("2024-02-29", Dates.monthEnd("2024-02-10"))
        assertEquals("2026-12-31", Dates.monthEnd("2026-12-01"))
        assertEquals("2026-11-27", Dates.fromUtcMillis(Dates.utcMillis("2026-11-27")!!))
    }

    @Test
    fun custom_period_picks_whole_months_years_and_calendar_days() {
        val period = PeriodModel { "2026-11-27" }
        period.choose(Period.Custom)
        // Bu ay: bu günə qədər; keçmiş ay: bütöv; gələcək ay seçilmir
        period.chooseMonth(11)
        assertEquals("2026-11-01" to "2026-11-27", period.from to period.to)
        assertTrue(period.isMonth(11))
        period.chooseMonth(2)
        assertEquals("2026-02-01" to "2026-02-28", period.from to period.to)
        period.chooseMonth(12)
        assertEquals("2026-02-01" to "2026-02-28", period.from to period.to)
        assertTrue(period.isFuture(12))
        // Keçən il: bütöv il; bu ildən sonraya keçmir
        period.stepYear(-1)
        period.chooseYear()
        assertEquals("2025-01-01" to "2025-12-31", period.from to period.to)
        assertTrue(period.isYear)
        period.stepYear(1)
        period.stepYear(1)
        assertEquals(2026, period.year)
        // Təqvim: gələcək gün götürülmür, başlanğıc sondan sonradırsa son da gəlir
        period.pickFrom("2026-12-01")
        assertEquals("2025-01-01", period.from)
        period.pickFrom("2026-03-05")
        assertEquals("2026-03-05" to "2026-03-05", period.from to period.to)
        period.pickTo("2026-01-10")
        assertEquals("2026-01-10" to "2026-01-10", period.from to period.to)
        // Öz seçimi yeniləmədə qalır
        period.refresh()
        assertEquals("2026-01-10" to "2026-01-10", period.from to period.to)
    }

    companion object {
        val REPORTS = """
            {"view":"reports.index","data":{"groups":{
              "Satış":{"sales-summary":["Satış","Satış xülasəsi","Ümumi gəlir."],"sales-by-day":["Satış","Günlər üzrə satış","Hər gün üçün çek sayı."]},
              "Anbar":{"low-stock":["Anbar","Az qalan stok","Minimum həddən aşağı."]}
            }}}
        """.trimIndent()

        val REPORT = """
            {"view":"reports.show","data":{"key":"sales-by-day","meta":["Satış","Günlər üzrə satış","Hər gün üçün çek sayı."],
              "columns":["Tarix","Çek","Gəlir"],
              "rows":[["26.11.2026",12,"450.00 ₼"],["27.11.2026",8,"300.50 ₼"]],
              "summary":["Cəmi",20,"750.50 ₼"],
              "from":"2026-10-31T20:00:00.000000Z","to":"2026-11-27T19:59:59.999999Z",
              "branches":[{"id":1,"name":"Mərkəz"},{"id":2,"name":"Gənclik"}],"terminals":[]}}
        """.trimIndent()

        private const val COFFEE = """{"id":1,"title":"Qəhvə","unit":"kg","quantity":"10.0000","min_quantity":"2.0000","cost_price":"30.0000","supplier":null}"""
        private const val FLOUR = """{"id":2,"title":"Un","unit":"kg","quantity":"2.5000","min_quantity":"5.0000","cost_price":"6.0000","supplier":{"id":4,"name":"Aqro MMC","phone":"+994501112233"}}"""
        private const val MILK = """{"id":3,"title":"Süd","unit":"l","quantity":"0.0000","min_quantity":"3.0000","cost_price":null,"supplier":null}"""
        private const val SUGAR = """{"id":4,"title":"Şəkər","unit":"kg","quantity":"8.0000","min_quantity":"1.0000","cost_price":"2.0000","supplier":null}"""
        private const val OIL = """{"id":5,"title":"Yağ","unit":"l","quantity":"1.0000","min_quantity":"1.0000","cost_price":"4.0000","supplier":null}"""

        /**
         * inventory/index: `status=out` → Süd, `status=low` → Un, Yağ; ümumi siyahı 2 səhifə (Qəhvə, Un, Süd / Şəkər, Yağ).
         * `stats` hər cavabda bütün anbar üzrədir. [query] verilibsə yalnız adında olanlar.
         */
        fun inventory(status: String?, page: String?, query: String? = null): String {
            val number = page?.toIntOrNull() ?: 1
            val (items, last) = when (status) {
                "out" -> listOf(MILK) to 1
                "low" -> listOf(FLOUR, OIL) to 1
                else -> (if (number == 2) listOf(SUGAR, OIL) else listOf(COFFEE, FLOUR, MILK)) to 2
            }
            val q = query?.lowercase()
            val shown = if (q.isNullOrBlank()) items else items.filter { Regex("\"title\":\"([^\"]*)\"").find(it)!!.groupValues[1].lowercase().contains(q) }
            return """{"view":"inventory.index","data":{"units":{"pc":"ədəd","g":"q","kg":"kq","ml":"ml","l":"l"},""" +
                """"stats":{"all":5,"in":2,"low":2,"out":1,"value":335,"unpriced":1},""" +
                """"items":{"current_page":$number,"last_page":${if (q.isNullOrBlank()) last else 1},"total":5,"data":[${shown.joinToString(",")}]}}}"""
        }

        val RETURNS = """
            {"view":"returns.index","data":{"from":"2026-11-26T20:00:00.000000Z","to":"2026-11-27T19:59:59.999999Z",
              "stats":{"voids":1,"void_amount":8,"refunds":1,"refund_amount":12.5,"waste_cost":3,"after_bill":1},
              "returns":[
                {"id":5,"kind":"refund","title":"Plov","quantity":2,"amount":"12.50","cost":"3.00","after_bill":true,"reason":"quality","note":"soyuq idi","stock_action":"restore",
                 "created_at":"2026-11-27T10:15:00.000000Z","order":{"id":1,"token_no":12,"table":{"id":3,"title":"Masa 3"}},
                 "order_creator":{"id":1,"name":"Aysel"},"requester":{"id":2,"name":"Kamran"},"approver":{"id":3,"name":"Rəşad"}},
                {"id":4,"kind":"void","title":"Çay","quantity":1,"amount":"8.00","cost":"0.00","after_bill":false,"reason":"other","note":null,"stock_action":"waste",
                 "created_at":"2026-11-27T09:00:00.000000Z","order":{"id":2,"token_no":13,"table":null},
                 "order_creator":null,"requester":{"id":2,"name":"Kamran"},"approver":null}
              ],"staff":[]}}
        """.trimIndent()

        val INVOICES = """
            {"view":"invoices.index","data":{"canRefund":true,"terminals":[],
              "invoices":{"current_page":2,"last_page":3,"total":51,"data":[
                {"id":7,"number":"INV-0007","status":"paid","total":"45.50","refunded_total":"5.00","created_at":"2026-11-27T10:00:00.000000Z",
                 "customer":{"id":1,"name":"Elvin","phone":"+99450"},"payment_type":{"id":1,"title":"Nağd"},
                 "orders":[{"id":1,"token_no":12,"items":[]},{"id":2,"token_no":13,"items":[]}]},
                {"id":6,"number":"INV-0006","status":"void","total":"10.00","refunded_total":"0.00","created_at":"2026-11-27T09:00:00.000000Z",
                 "customer":null,"payment_type":{"id":2,"title":"Kart"},"orders":[{"id":3,"token_no":11,"items":[]}]}
              ]}}}
        """.trimIndent()

        val RECEIPT = """
            {"view":"print.receipt","data":{"invoice":{"id":7,"number":"INV-0007","status":"paid","created_at":"2026-11-27T10:00:00.000000Z",
              "sub_total":"40.00","discount_total":"2.00","tax_total":"0.00","service_charge_total":"4.00","delivery_fee":"0.00","total":"45.50","refunded_total":"5.00",
              "void_reason":null,"customer":null,"payment_type":{"id":1,"title":"Nağd"},"creator":{"id":2,"name":"Kamran"},
              "orders":[{"id":1,"token_no":12,"table":{"id":3,"title":"Masa 3"},"creator":{"id":1,"name":"Aysel"},"items":[
                {"id":1,"title":"Plov","variant_title":"Böyük","quantity":2,"price":"12.00","status":"served"},
                {"id":2,"title":"Kola","variant_title":null,"quantity":1,"price":"2.00","status":"cancelled"},
                {"id":3,"title":"Çay","variant_title":null,"quantity":1,"price":"0.00","gift_price":"1.50","status":"served"}
              ]}]},
              "tenant":{"id":1,"name":"Dükan"}}}
        """.trimIndent()
    }
}
