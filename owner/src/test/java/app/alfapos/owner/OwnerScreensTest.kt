package app.alfapos.owner

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.alfapos.shared.clockOverride
import app.alfapos.shared.owner.DraftLine
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.ui.OwnerApp
import app.alfapos.shared.owner.ui.OwnerScreen
import app.alfapos.shared.owner.ui.OwnerState
import app.alfapos.shared.owner.ui.OwnerTab
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.update.AppUpdates
import com.github.takahirom.roborazzi.captureRoboImage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class OwnerScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone: java.util.TimeZone = java.util.TimeZone.getDefault()

    /** Ekran şəkilləri gün və saata bağlıdır (salamlama, saatlıq qrafik): saat sabitdir, 2026-11-27 12:00 UTC. */
    @Before
    fun fixClock() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        clockOverride = { java.time.Instant.parse("2026-11-27T12:00:00Z").toEpochMilli() }
    }

    @After
    fun releaseClock() {
        clockOverride = null
        java.util.TimeZone.setDefault(zone)
    }

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = MemoryStore()

    /** Telefonda şifrələnmiş saxlayıcıdır (SecureStore); testdə yaddaşda. Yeni OwnerState = tətbiqin yenidən açılması. */
    private val session = MemoryStore()

    /** /dashboard sorğularının Cookie başlıqları. */
    private val dashboardCookies = java.util.Collections.synchronizedList(mutableListOf<String>())

    /** Hər sorğu: metod + yol (tətbiq yalnız oxuyur, giriş/çıxışdan başqa POST olmamalıdır). */
    private val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var expired = false
    @Volatile private var wrongPassword = false
    @Volatile private var purchaseFails = false
    @Volatile private var purchaseOffline = false
    @Volatile private var purchaseConflict = false
    @Volatile private var loginId = 3
    @Volatile private var purchaseGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    private val purchaseBodies = java.util.Collections.synchronizedList(mutableListOf<String>())

    private val engine = MockEngine { request ->
        requests += request.method.value + " " + request.url.encodedPath
        when (request.url.encodedPath) {
            "/native/owner-login" -> if (wrongPassword) {
                respond("""{"message":"x","errors":{"email":["Email və ya parol yanlışdır."]}}""", HttpStatusCode.UnprocessableEntity, json)
            } else {
                respond(
                    """{"user":{"id":$loginId,"name":"Rəşad","role":"admin","scopes":[]},"shop":"Dükan"}""", HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.SetCookie to listOf("alfapos_session=s3ss10n; expires=Wed, 01 Jan 2031 00:00:00 GMT; path=/; secure; httponly")),
                )
            }
            "/dashboard" -> {
                dashboardCookies += request.headers[HttpHeaders.Cookie].orEmpty()
                if (expired) respond("{}", HttpStatusCode.Unauthorized, json) else respond(DASHBOARD, HttpStatusCode.OK, json)
            }
            "/dashboard/reports" -> respond(REPORTS, HttpStatusCode.OK, json)
            "/dashboard/reports/sales-by-day" -> respond(WIDE_REPORT, HttpStatusCode.OK, json)
            "/dashboard/inventory" -> respond(
                inventory(request.url.parameters["status"], request.url.parameters["page"], request.url.parameters["q"]), HttpStatusCode.OK, json,
            )
            "/dashboard/returns" -> respond(RETURNS, HttpStatusCode.OK, json)
            "/dashboard/invoices" -> respond(INVOICES, HttpStatusCode.OK, json)
            "/dashboard/invoices/7/receipt" -> respond(RECEIPT, HttpStatusCode.OK, json)
            "/native/owner/purchase-form" -> respond(PURCHASE_FORM, HttpStatusCode.OK, json)
            "/native/owner/purchases" -> {
                purchaseBodies += (request.body as TextContent).text
                purchaseGate?.await()
                if (purchaseOffline) throw java.io.IOException("şəbəkə yoxdur")
                if (purchaseConflict) {
                    respond("""{"code":"key_reused","message":"Bu səbət əvvəl başqa tərkiblə yazılıb. Son bazarlıqları yoxlayın."}""", HttpStatusCode.Conflict, json)
                } else if (purchaseFails) {
                    respond("""{"message":"x","errors":{"account_id":["Hansı balansdan ödənildiyini seçin."]}}""", HttpStatusCode.UnprocessableEntity, json)
                } else {
                    respond("""{"status":"saved","id":9,"total":45.6}""", HttpStatusCode.OK, json)
                }
            }
            else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
        }
    }

    private fun newState() = OwnerState(OwnerAuth(store, OwnerAuth.client(engine, session), appVersion = "1.0.0"), appVersion = "1.0.0")

    /** Ekransız giriş: sonra yeni OwnerState "yenidən açılmış tətbiq" kimi yaradılır. */
    private fun signInWithoutUi() {
        val first = newState()
        first.email = "sahib@dukan.az"
        runBlocking { first.login("gizli123") }
        assertEquals(OwnerScreen.Main, first.screen)
    }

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

    private class FakeUpdates(override val version: String = "1.1.0") : AppUpdates {
        override var checking by mutableStateOf(false)
        var calls = 0

        override fun checkNow() {
            calls++
        }
    }

    @Test
    fun today_bottom_line_checks_for_updates() {
        val state = loggedIn()
        val updates = FakeUpdates()
        state.updates = updates
        compose.onNodeWithTag("update_check").performScrollTo().assertIsDisplayed().assertTextEquals("Versiya 1.1.0 · Yeniləməni yoxla")
        shot("today_update")
        compose.onNodeWithTag("update_check").performClick()
        assertEquals(1, updates.calls)
        updates.checking = true
        compose.onNodeWithTag("update_check").assertTextEquals("Versiya 1.1.0 · Yoxlanılır...")
    }

    @Test
    fun today_has_no_update_line_without_updates() {
        loggedIn()
        compose.onNodeWithTag("update_check").assertDoesNotExist()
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
        listOf("Bu gün", "Hesabatlar", "Anbar", "Bazarlıq", "Ləğvlər", "Fakturalar").forEach { compose.onNodeWithTag("tab_$it").assertIsDisplayed() }
        shot("today")
        // Saatlar üzrə satış: "keçən həftə" sırası toxunanda gizlənir; ikisi birdən söndürülmür
        compose.onNodeWithTag("series_last_week").performScrollTo().performClick()
        compose.onNodeWithTag("series_today").performClick()
        compose.waitForIdle()
        shot("today_hourly_toggle")
        compose.onNodeWithTag("series_last_week").performClick()
        compose.onNodeWithText("Top məhsullar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Plov").performScrollTo().assertIsDisplayed()
        shot("today_more")
        // Yalnız oxuyur: girişdən başqa yazı sorğusu yoxdur
        val writes = requests.filter { !it.startsWith("GET ") }
        assertEquals(listOf("POST /native/owner-login"), writes)
        // Son e-poçt yadda qalır, parol yox
        assertEquals("sahib@dukan.az", store.get("owner_email"))
    }

    private fun open(tab: String) {
        compose.onNodeWithTag("tab_$tab").performClick()
        compose.waitForIdle()
    }

    @Test
    fun reports_list_and_wide_table() {
        val state = loggedIn()
        open("Hesabatlar")
        assertEquals(OwnerTab.Reports, state.tab)
        settle { state.reports.links != null }
        compose.onNodeWithText("Satış").assertIsDisplayed()
        compose.onNodeWithText("Günlər üzrə satış").assertIsDisplayed()
        compose.onNodeWithText("Az qalan stok").assertIsDisplayed()
        shot("reports")
        compose.onNodeWithTag("reports_search").performTextInput("gün")
        compose.waitForIdle()
        compose.onAllNodesWithText("Satış xülasəsi").assertCountEquals(0)

        compose.onNodeWithText("Günlər üzrə satış").performClick()
        settle { state.reports.table != null }
        compose.onNodeWithText("Günlər üzrə satış").assertIsDisplayed()
        // Bir neçə filial: filial seçimi görünür
        compose.onNodeWithText("Bütün filiallar").assertIsDisplayed()
        compose.onNodeWithText("26.11.2026").assertIsDisplayed()
        compose.onNodeWithTag("report_total").assertIsDisplayed()
        compose.onNodeWithText("Cəmi").assertIsDisplayed()
        shot("report_table")

        // Dünən → yeni sorğu
        compose.onNodeWithText("Dünən").performClick()
        settle { requests.count { it == "GET /dashboard/reports/sales-by-day" } == 2 && !state.busy }
        // Öz tarixi: il + ay çipləri, oxlar və təqvim
        compose.onNodeWithText("Tarix seç").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("from_prev").assertIsDisplayed()
        compose.onNodeWithTag("to_next").assertIsDisplayed()
        compose.onNodeWithTag("from_calendar").assertIsDisplayed()
        compose.onNodeWithTag("month_1").performClick()
        compose.waitForIdle()
        val period = state.reports.period
        assertEquals(period.year.toString() + "-01-01", period.from)
        assertEquals(period.year.toString() + "-01-31", period.to)
        shot("report_custom_dates")

        assertTrue(state.back())
        compose.waitForIdle()
        assertEquals(null, state.reports.open)
        compose.onNodeWithText("Günlər üzrə satış").assertIsDisplayed()
        // Axtarış hesabatdan qayıdanda yerində qalır
        assertEquals("gün", state.reports.search)
        compose.onAllNodesWithText("Satış xülasəsi").assertCountEquals(0)
    }

    @Test
    fun stock_puts_low_items_first() {
        val state = loggedIn()
        open("Anbar")
        settle { state.stock.rows != null }
        compose.onNodeWithText("Un").assertIsDisplayed()
        compose.onAllNodesWithTag("stock_low").assertCountEquals(3)
        // Kartlar serverin stats-ından
        compose.onNodeWithText("5 məhsul · 2 az qalıb · 1 bitib").assertIsDisplayed()
        shot("stock")
        // Qalanı səhifə-səhifə
        compose.onNodeWithTag("stock_more").performScrollTo().performClick()
        settle { state.stock.list?.hasMore == false && !state.busy }
        compose.onNodeWithText("Şəkər").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Yağ").assertCountEquals(1)
        // Axtarış serverə gedir
        compose.onNodeWithTag("stock_search").performScrollTo().performTextInput("qəh")
        settle { state.stock.query == "qəh" && !state.busy }
        compose.onNodeWithText("Qəhvə").assertIsDisplayed()
        compose.onAllNodesWithText("Un").assertCountEquals(0)
        assertTrue(requests.contains("GET /dashboard/inventory"))
        shot("stock_search")
    }

    @Test
    fun returns_tab() {
        val state = loggedIn()
        open("Ləğvlər")
        settle { state.returns.list != null }
        compose.onNodeWithText("2 × Plov").assertIsDisplayed()
        compose.onNodeWithText("çekdən sonra").assertIsDisplayed()
        compose.onNodeWithText("Keyfiyyət (soyuq, bişməyib, dad)").assertIsDisplayed()
        shot("returns")
    }

    @Test
    fun invoices_load_more_and_detail() {
        val state = loggedIn()
        open("Fakturalar")
        settle { state.invoices.items.isNotEmpty() }
        compose.onNodeWithText("INV-0007").assertIsDisplayed()
        compose.onNodeWithText("Ləğv").assertIsDisplayed()
        shot("invoices")
        compose.onNodeWithTag("invoices_more").performScrollTo().performClick()
        settle { requests.count { it == "GET /dashboard/invoices" } == 2 && !state.busy }

        compose.onAllNodesWithText("INV-0007")[0].performClick()
        settle { state.invoices.detail != null }
        compose.onNodeWithText("2 × Plov (Böyük)").assertIsDisplayed()
        compose.onNodeWithText("Hədiyyə").assertIsDisplayed()
        compose.onNodeWithText("Masa 3").assertIsDisplayed()
        // Çap, qaytarma, ləğv düymələri yoxdur
        compose.onAllNodesWithText("Çap").assertCountEquals(0)
        compose.onAllNodesWithText("Qaytar").assertCountEquals(0)
        // Yükləmə alınmasa yenidən cəhd: başlıqda yeniləmə
        compose.onNodeWithTag("invoice_refresh").performClick()
        settle { requests.count { it == "GET /dashboard/invoices/7/receipt" } == 2 && !state.busy }
        shot("invoice_detail")
        assertTrue(state.back())
        compose.waitForIdle()
        assertEquals(null, state.invoices.detail)
        assertEquals(false, state.back())
    }

    @Test
    fun purchase_tab_builds_basket_and_saves() {
        val state = loggedIn()
        open("Bazarlıq")
        assertEquals(OwnerTab.Purchase, state.tab)
        settle { state.purchase.form != null }
        compose.onNodeWithText("Un").assertIsDisplayed()
        compose.onNodeWithText("Son bazarlıqlar").assertIsDisplayed()
        shot("purchase")

        // Mala toxun: qiymət hazır gəlir, miqdar vergüllə yazılır
        compose.onNodeWithText("Un").performClick()
        compose.onNodeWithText("22.8").assertIsDisplayed()
        compose.onNodeWithTag("line_qty").performTextInput("2,5")
        compose.onNodeWithTag("line_confirm").performClick()
        compose.waitForIdle()
        assertEquals(listOf(DraftLine(5, "Un", "kg", 2.5, 22.8)), state.purchase.draft.lines)
        assertTrue(session.get("purchase_draft")!!.contains("\"Un\""))
        compose.onNodeWithTag("purchase_total").assertTextEquals("57.00 ₼")
        compose.onAllNodesWithText("Son bazarlıqlar").assertCountEquals(0)

        // Yeni mal: siyahıda yoxdur, adı ilə gedir
        compose.onNodeWithTag("purchase_new").performClick()
        compose.onNodeWithTag("new_name").performTextInput("Limon")
        compose.onNodeWithTag("new_qty").performTextInput("1")
        compose.onNodeWithTag("new_price").performTextInput("4,5")
        compose.onNodeWithTag("new_confirm").performClick()
        compose.waitForIdle()
        assertEquals(DraftLine(null, "Limon", "pc", 1.0, 4.5), state.purchase.draft.lines[1])
        compose.onNodeWithTag("purchase_total").assertTextEquals("61.50 ₼")
        // Silmək
        compose.onNodeWithTag("basket_remove_1").performClick()
        compose.waitForIdle()
        assertEquals(1, state.purchase.draft.lines.size)
        shot("purchase_basket")

        val key = state.purchase.draft.key
        compose.onNodeWithTag("purchase_save").performClick()
        compose.onNodeWithText("Kassa · 120.50 ₼").assertIsDisplayed()
        compose.onNodeWithText("Windows kassaya göndəriləcək").assertIsDisplayed()
        compose.onNodeWithTag("pay_confirm").performClick()
        settle { state.purchase.notice != null && !state.purchase.submitting }

        assertEquals("Bazarlıq yazıldı: 45.60 ₼", state.purchase.notice)
        compose.onNodeWithText("Bazarlıq yazıldı: 45.60 ₼").assertIsDisplayed()
        assertTrue(state.purchase.draft.lines.isEmpty())
        assertNotEquals(key, state.purchase.draft.key)
        assertEquals(null, session.get("purchase_draft"))
        val sent = purchaseBodies.single()
        assertTrue(sent, sent.contains("\"key\":\"$key\"") && sent.contains("\"account_id\":1") && sent.contains("\"purchase_item_id\":5"))
        // Form yenidən yükləndi (son bazarlıqlar, balanslar)
        assertEquals(2, requests.count { it == "GET /native/owner/purchase-form" })
    }

    @Test
    fun failed_purchase_keeps_basket_and_key() {
        val state = loggedIn()
        open("Bazarlıq")
        settle { state.purchase.form != null }
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        val key = state.purchase.draft.key
        purchaseFails = true
        runBlocking { state.purchase.submit(1, null, "") }
        assertEquals("Hansı balansdan ödənildiyini seçin.", state.error)
        assertEquals(1, state.purchase.draft.lines.size)
        assertEquals(key, state.purchase.draft.key)
        assertEquals(null, state.purchase.notice)
        assertTrue(session.get("purchase_draft")!!.contains(key))
        // 422 dəqiq rəddir: səbət "nəticəsi bilinmir" deyil, redaktə açıqdır
        assertFalse(state.purchase.draft.pending)
        state.purchase.add(DraftLine(null, "Limon", "kg", 1.0, 4.0))
        assertEquals(2, state.purchase.draft.lines.size)
        state.purchase.remove(1)
        // Təkrar cəhd eyni açarla gedir
        purchaseFails = false
        runBlocking { state.purchase.submit(1, null, "") }
        assertEquals(2, purchaseBodies.count { it.contains("\"key\":\"$key\"") })
        assertTrue(state.purchase.draft.lines.isEmpty())
    }

    /** Cavabı itən göndəriş: səbət "nəticəsi bilinmir" qalır. */
    private fun offlineSubmit(state: OwnerState) {
        open("Bazarlıq")
        settle { state.purchase.form != null }
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        purchaseOffline = true
        runBlocking { state.purchase.submit(1, null, "Qeyd") }
        purchaseOffline = false
    }

    @Test
    fun offline_submit_stays_pending_and_resend_uses_the_same_key() {
        val state = loggedIn()
        offlineSubmit(state)
        val key = state.purchase.draft.key
        assertTrue(state.purchase.draft.pending)
        assertTrue(state.error!!.isNotBlank())
        assertTrue(session.get("purchase_draft")!!.contains("\"pending\""))
        // Redaktə bağlıdır
        state.purchase.add(DraftLine(null, "Limon", "kg", 1.0, 4.0))
        state.purchase.update(0, 9.0, 9.0)
        state.purchase.remove(0)
        assertEquals(listOf(DraftLine(5, "Un", "kg", 2.0, 22.8)), state.purchase.draft.lines)
        compose.onNodeWithTag("purchase_pending_note").assertIsDisplayed()
        compose.onNodeWithTag("purchase_save").assertDoesNotExist()
        shot("purchase_pending")

        compose.onNodeWithTag("purchase_resend").performClick()
        settle { !state.purchase.submitting && !state.purchase.draft.pending }
        assertTrue(state.purchase.draft.lines.isEmpty())
        assertNotEquals(key, state.purchase.draft.key)
        assertEquals(null, session.get("purchase_draft"))
        assertEquals(2, purchaseBodies.size)
        assertEquals(purchaseBodies[0], purchaseBodies[1])
        assertTrue(purchaseBodies[1].contains("\"key\":\"$key\"") && purchaseBodies[1].contains("\"account_id\":1") && purchaseBodies[1].contains("Qeyd"))
    }

    @Test
    fun pending_draft_survives_a_restart() {
        val state = loggedIn()
        offlineSubmit(state)
        val again = newState().purchase.draft
        assertEquals(state.purchase.draft, again)
        assertTrue(again.pending)
    }

    @Test
    fun discarding_a_pending_basket_gives_a_new_key() {
        val state = loggedIn()
        offlineSubmit(state)
        val key = state.purchase.draft.key
        compose.onNodeWithTag("purchase_discard").performClick()
        compose.onNodeWithTag("discard_confirm").performClick()
        settle { state.purchase.draft.lines.isEmpty() }
        assertFalse(state.purchase.draft.pending)
        assertNotEquals(key, state.purchase.draft.key)
        assertEquals(null, session.get("purchase_draft"))
    }

    @Test
    fun key_conflict_shows_the_server_message_and_stays_pending() {
        val state = loggedIn()
        open("Bazarlıq")
        settle { state.purchase.form != null }
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        purchaseConflict = true
        runBlocking { state.purchase.submit(1, null, "") }
        assertEquals("Bu səbət əvvəl başqa tərkiblə yazılıb. Son bazarlıqları yoxlayın.", state.error)
        assertTrue(state.purchase.draft.pending)
        assertEquals(1, state.purchase.draft.lines.size)
    }

    private fun signInAgain(state: OwnerState) {
        compose.onNodeWithTag("login_password").performTextInput("gizli123")
        compose.onNodeWithTag("login_submit").performClick()
        settle { state.screen == OwnerScreen.Main }
    }

    @Test
    fun session_expiry_keeps_the_basket_for_the_same_owner() {
        val state = loggedIn()
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        val before = state.purchase.draft
        expired = true
        compose.onNodeWithTag("today_refresh").performClick()
        settle { state.screen == OwnerScreen.Login }
        assertTrue(session.get("purchase_draft") != null)

        expired = false
        signInAgain(state)
        assertEquals(before, state.purchase.draft)
        // Tətbiq bağlanıb açılsa da qalır
        assertEquals(before, newState().purchase.draft)
    }

    @Test
    fun another_owner_does_not_inherit_the_basket() {
        val state = loggedIn()
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        val before = state.purchase.draft
        expired = true
        compose.onNodeWithTag("today_refresh").performClick()
        settle { state.screen == OwnerScreen.Login }

        expired = false
        loginId = 4
        signInAgain(state)
        assertTrue(state.purchase.draft.lines.isEmpty())
        assertNotEquals(before.key, state.purchase.draft.key)
        assertEquals(null, session.get("purchase_draft"))
    }

    @Test
    fun basket_is_frozen_while_submitting() {
        val state = loggedIn()
        open("Bazarlıq")
        settle { state.purchase.form != null }
        state.purchase.add(DraftLine(5, "Un", "kg", 2.0, 22.8))
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        purchaseGate = gate
        runBlocking {
            val job = launch { state.purchase.submit(1, null, "") }
            while (!state.purchase.submitting) yield()
            state.purchase.add(DraftLine(null, "Limon", "kg", 1.0, 4.0))
            state.purchase.update(0, 9.0, 9.0)
            state.purchase.remove(0)
            assertEquals(listOf(DraftLine(5, "Un", "kg", 2.0, 22.8)), state.purchase.draft.lines)
            gate.complete(Unit)
            job.join()
        }
        assertTrue(state.purchase.draft.lines.isEmpty())
        assertEquals(1, purchaseBodies.size)
    }

    @Test
    fun logout_forgets_the_purchase_draft() {
        val state = loggedIn()
        state.purchase.add(DraftLine(null, "Limon", "kg", 1.0, 4.0))
        assertTrue(session.get("purchase_draft") != null)
        compose.onNodeWithTag("today_logout").performClick()
        compose.onNodeWithText("Çıx").performClick()
        settle { state.screen == OwnerScreen.Login }
        assertEquals(null, session.get("purchase_draft"))
        assertTrue(state.purchase.draft.lines.isEmpty())
    }

    @Test
    fun owner_data_only_uses_get() {
        val state = loggedIn()
        open("Hesabatlar")
        settle { state.reports.links != null }
        compose.onNodeWithText("Günlər üzrə satış").performClick()
        settle { state.reports.table != null }
        open("Anbar")
        settle { state.stock.rows != null }
        open("Ləğvlər")
        settle { state.returns.list != null }
        open("Fakturalar")
        settle { state.invoices.items.isNotEmpty() }
        compose.onNodeWithTag("invoices_more").performScrollTo().performClick()
        settle { requests.count { it == "GET /dashboard/invoices" } == 2 && !state.busy }
        compose.onAllNodesWithText("INV-0007")[0].performClick()
        settle { state.invoices.detail != null }
        val writes = requests.filter { !it.startsWith("GET ") }
        assertEquals(listOf("POST /native/owner-login"), writes)
        listOf("/dashboard/reports", "/dashboard/inventory", "/dashboard/returns", "/dashboard/invoices", "/dashboard/reports/sales-by-day", "/dashboard/invoices/7/receipt")
            .forEach { path -> assertTrue(path, requests.contains("GET $path")) }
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
    fun session_survives_app_restart() {
        signInWithoutUi()
        assertTrue(session.get("session_cookies")!!.contains("s3ss10n"))

        val restarted = newState()
        assertEquals(OwnerScreen.Main, restarted.screen)
        assertEquals("Rəşad", restarted.owner?.name)
        compose.setContent { OwnerApp(restarted) }
        settle { restarted.today != null }
        compose.onNodeWithText("Xoş gəldiniz, Rəşad 👋").assertIsDisplayed()
        // Yenidən giriş yoxdur, saxlanmış cookie göndərilir
        assertEquals(1, requests.count { it == "POST /native/owner-login" })
        assertTrue(dashboardCookies.last().contains("alfapos_session=s3ss10n"))
    }

    @Test
    fun restored_but_expired_session_returns_to_login_and_is_forgotten() {
        signInWithoutUi()
        expired = true

        val restarted = newState()
        compose.setContent { OwnerApp(restarted) }
        settle { restarted.screen == OwnerScreen.Login }
        compose.onNodeWithText("Sessiya bitib. Yenidən daxil olun.").assertIsDisplayed()
        assertEquals(null, session.get("session_cookies"))
        assertEquals(null, session.get("owner"))
        // Növbəti açılış birbaşa giriş ekranıdır
        assertEquals(OwnerScreen.Login, newState().screen)
    }

    @Test
    fun logout_forgets_the_saved_session() {
        val state = loggedIn()
        compose.onNodeWithTag("today_logout").performClick()
        compose.onNodeWithText("Çıx").performClick()
        settle { state.screen == OwnerScreen.Login }
        assertEquals(null, session.get("session_cookies"))
        assertEquals(OwnerScreen.Login, newState().screen)
    }

    @Test
    fun today_reloads_when_the_tab_is_reentered_and_on_resume() {
        val state = loggedIn()
        val loads = { requests.count { it == "GET /dashboard" } }
        assertEquals(1, loads())
        open("Hesabatlar")
        open("Bu gün")
        settle { loads() == 2 }
        // Activity.onResume kimi: dəyişiklik dərhal tətbiq olunur (test axınından yazılan vəziyyət)
        compose.runOnIdle { Snapshot.withMutableSnapshot { state.resume() } }
        settle { loads() == 3 }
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
        /** Geniş hesabat: telefonda üfüqi sürüşür, birinci sütun yerində qalır. */
        val WIDE_REPORT = """
            {"view":"reports.show","data":{"key":"sales-by-day","meta":["Satış","Günlər üzrə satış","Hər gün üçün çek sayı."],
              "columns":["Tarix","Çek","Gəlir","Endirim","Vergi","Servis","Qaytarılan","Xalis"],
              "rows":[["26.11.2026",12,"450.00 ₼","10.00 ₼","0.00 ₼","40.00 ₼","0.00 ₼","480.00 ₼"],["27.11.2026",8,"300.50 ₼","0.00 ₼","0.00 ₼","27.00 ₼","12.50 ₼","315.00 ₼"]],
              "summary":["Cəmi",20,"750.50 ₼","10.00 ₼","0.00 ₼","67.00 ₼","12.50 ₼","795.00 ₼"],
              "branches":[{"id":1,"name":"Mərkəz"},{"id":2,"name":"Gənclik"}],"terminals":[]}}
        """.trimIndent()

        val PURCHASE_FORM = """
            {"items":[{"id":5,"name":"Un","unit":"kg","unit_label":"kq","price":22.8},{"id":6,"name":"Şəkər","unit":"kg","unit_label":"kq","price":null},
                      {"id":7,"name":"Süd","unit":"l","unit_label":"l","price":2.1}],
             "accounts":[{"id":1,"name":"Kassa","balance":120.5},{"id":2,"name":"Bank","balance":1500}],
             "suppliers":[{"id":3,"name":"Aqro MMC"}],
             "units":{"pc":"ədəd","g":"q","kg":"kq","ml":"ml","l":"l"},"to_kassa":true,
             "recent":[{"id":11,"date":"2026-11-29","total":45.6,"paid":"Kassa","lines":"Un, Şəkər"},{"id":10,"date":"2026-11-27","total":80,"paid":"Nisyə · Aqro MMC","lines":"Süd"}]}
        """.trimIndent()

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
