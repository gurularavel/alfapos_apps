package app.alfapos.shared.owner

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
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PurchasesTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val seen = mutableListOf<HttpRequestData>()
    private var postReply = """{"status":"saved","id":9,"total":45.6}"""

    private val api = PurchaseApi(
        OwnerAuth.client(
            MockEngine { request ->
                seen += request
                when (request.url.encodedPath) {
                    "/native/owner/purchase-form" -> respond(FORM, HttpStatusCode.OK, json)
                    else -> respond(postReply, HttpStatusCode.OK, json)
                }
            },
        ),
    )

    private val draft = PurchaseDraft("abcdef0123456789abcdef0123456789", listOf(DraftLine(5, "Un", "kg", 2.0, 22.8)))

    private fun body() = (seen.last().body as TextContent).text

    @Test
    fun form_parses_items_accounts_and_recent() = runTest {
        val form = api.form()

        assertEquals("/native/owner/purchase-form", seen.single().url.encodedPath)
        assertEquals(PurchaseItem(5, "Un", "kg", "kq", 22.8), form.items[0])
        assertNull(form.items[1].price)
        assertEquals(listOf(PurchaseAccount(1, "Kassa", 120.5), PurchaseAccount(2, "Bank", 0.0)), form.accounts)
        assertEquals(listOf(PurchaseSupplier(3, "Aqro MMC")), form.suppliers)
        assertEquals(mapOf("kg" to "kq", "pc" to "ədəd"), form.units)
        assertTrue(form.toKassa)
        assertEquals(RecentPurchase(11, "2026-11-30", 45.6, "Kassa", "Un, Şəkər"), form.recent.single())
    }

    @Test
    fun submit_sends_lines_and_key_and_reads_saved() = runTest {
        val result = api.submit(draft, accountId = 1, supplierId = null, notes = " bazardan ")

        assertEquals(PurchaseResult.Saved(9, 45.6), result)
        assertEquals("/native/owner/purchases", seen.single().url.encodedPath)
        val sent = body()
        assertTrue(sent.contains("\"key\":\"abcdef0123456789abcdef0123456789\""), sent)
        assertTrue(sent.contains("\"lines\":[{\"purchase_item_id\":5"), sent)
        assertTrue(sent.contains("\"quantity\":2.0"), sent)
        assertTrue(sent.contains("\"account_id\":1"), sent)
        assertTrue(sent.contains("\"to_stock\":1"), sent)
        assertTrue(sent.contains("\"notes\":\"bazardan\""), sent)
        assertFalse(sent.contains("on_credit"), sent)
    }

    @Test
    fun new_item_line_is_sent_by_name() = runTest {
        api.submit(PurchaseDraft("abcdef0123456789", listOf(DraftLine(null, "Limon", "kg", 1.5, 4.0))), 1, null, "")
        val sent = body()
        assertFalse(sent.contains("purchase_item_id"), sent)
        assertTrue(sent.contains("\"name\":\"Limon\""), sent)
        assertFalse(sent.contains("notes"), sent)
    }

    @Test
    fun submit_on_credit_sends_supplier_without_account() = runTest {
        api.submit(draft, accountId = null, supplierId = 3, notes = "")

        val sent = body()
        assertTrue(sent.contains("\"on_credit\":1"), sent)
        assertTrue(sent.contains("\"supplier_id\":3"), sent)
        assertFalse(sent.contains("account_id"), sent)
    }

    @Test
    fun queued_response_gives_queued() = runTest {
        postReply = """{"status":"queued"}"""
        assertEquals(PurchaseResult.Queued, api.submit(draft, 1, null, ""))
    }

    @Test
    fun draft_survives_reload_and_clear_renews_key() {
        val store = MemoryStore()
        val first = DraftStore(store)
        val empty = first.load()
        assertTrue(empty.lines.isEmpty())
        assertEquals(32, empty.key.length)

        val saved = empty.copy(lines = listOf(DraftLine(5, "Un", "kg", 2.0, 22.8), DraftLine(null, "Limon", "kg", 1.5, 4.0)))
        first.save(saved)

        val reopened = DraftStore(store).load()
        assertEquals(saved, reopened)
        assertEquals(51.6, reopened.total)

        val cleared = DraftStore(store).clear()
        assertTrue(cleared.lines.isEmpty())
        assertNotEquals(saved.key, cleared.key)
        assertTrue(DraftStore(store).load().lines.isEmpty())
    }

    @Test
    fun comma_decimals_are_accepted() {
        assertEquals(2.5, parseDecimal("2,5"))
        assertEquals(2.5, parseDecimal(" 2.5 "))
        assertNull(parseDecimal("abc"))
    }

    companion object {
        private const val FORM = """
            {"items":[{"id":5,"name":"Un","unit":"kg","unit_label":"kq","price":22.8},{"id":6,"name":"Şəkər","unit":"kg","unit_label":"kq","price":null}],
             "accounts":[{"id":1,"name":"Kassa","balance":120.5},{"id":2,"name":"Bank","balance":0}],
             "suppliers":[{"id":3,"name":"Aqro MMC"}],
             "units":{"kg":"kq","pc":"ədəd"},"to_kassa":true,
             "recent":[{"id":11,"date":"2026-11-30","total":45.6,"paid":"Kassa","lines":"Un, Şəkər"}]}
        """
    }
}
