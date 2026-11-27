package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.Money
import app.alfapos.shared.net.Offline
import app.alfapos.shared.net.SessionExpired
import app.alfapos.shared.print.DocPrinter
import app.alfapos.shared.print.PrintDoc
import app.alfapos.shared.print.PrintFailed
import app.alfapos.shared.print.PrintSettings
import app.alfapos.shared.print.PrinterAddresses
import app.alfapos.shared.print.receiptPrinter
import app.alfapos.shared.store.MemoryStore
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.waiter.Dates
import app.alfapos.shared.waiter.ItemMove
import app.alfapos.shared.waiter.MenuItem
import app.alfapos.shared.waiter.OrderDetail
import app.alfapos.shared.waiter.OrderLine
import app.alfapos.shared.waiter.Reservation
import app.alfapos.shared.waiter.ReservationDay
import app.alfapos.shared.waiter.ReservationDraft
import app.alfapos.shared.waiter.Moved
import app.alfapos.shared.waiter.Seating
import app.alfapos.shared.waiter.SentOrder
import app.alfapos.shared.waiter.Staff
import app.alfapos.shared.waiter.TableCard
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.WaiterCall
import app.alfapos.shared.waiter.WaiterCart
import app.alfapos.shared.waiter.WaiterMenu
import app.alfapos.shared.waiter.WaiterOrders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** Ofisiant tətbiqinin ekranları: qoşulma kodu, PIN, masalar, masanın hesabı, menyu, çağırışlar, rezervlər. */
sealed interface WaiterScreen {
    data object Pair : WaiterScreen
    data object Pin : WaiterScreen
    data object Tables : WaiterScreen
    data class Order(val table: TableCard) : WaiterScreen
    data class Menu(val table: TableCard) : WaiterScreen
    data object Calls : WaiterScreen
    data object Reservations : WaiterScreen
    data object Printers : WaiterScreen
}

/**
 * Ekranlar arası vəziyyət. Cihaz qoşulubsa `Pin`, yoxsa `Pair` ilə başlayır; girişdən sonra `Tables`.
 * Şəbəkə sorğuları [guarded] ilə çağırılır: `SessionExpired` istifadəçini PIN ekranına qaytarır,
 * `ApiError` / `Offline` isə [error] kimi ekranda göstərilir. [busy] sayğacdır: paralel sorğulardan
 * biri bitəndə digəri hələ gedirsə, `busy` açıq qalır.
 */
class WaiterState(
    private val auth: WaiterAuth,
    private val store: ConnectionStore,
    val deviceName: String = "Ofisiant telefonu",
    val appVersion: String = "1.0.0",
    /** Bu telefonun printer ünvanları (Printerlər ekranı). */
    val printers: PrinterAddresses = PrinterAddresses(MemoryStore()),
    private val printer: DocPrinter = receiptPrinter(),
    /** Çap ekrandan asılı deyil: göndərişdən sonra Masalar açılanda da davam edir. */
    private val printScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val saved = store.load()

    var screen: WaiterScreen by mutableStateOf(if (saved != null) WaiterScreen.Pin else WaiterScreen.Pair)
        private set
    var shop: String by mutableStateOf(saved?.shop.orEmpty())
        private set
    var serverLabel: String by mutableStateOf(saved?.let(::label).orEmpty())
        private set
    private var running: Int by mutableStateOf(0)
    val busy: Boolean get() = running > 0
    var error: String? by mutableStateOf(null)
        private set

    /** Çap alınmadı (sifariş, köçürmə yerindədir): Masalar və hesab ekranında qırmızı zolaq. */
    var printError: String? by mutableStateOf(null)
        private set

    /** Hesab çeki çap olunur: düymə bağlıdır. */
    var printingCheck: Boolean by mutableStateOf(false)
        private set

    /** Bootstrap-dakı çap ayarları (avtomatik mətbəx çeki, kağız eni, şöbələr). */
    var printSettings: PrintSettings by mutableStateOf(PrintSettings())
        private set

    /** Uğurlu əməliyyatın mesajı (Masalar ekranında yaşıl zolaq). */
    var notice: String? by mutableStateOf(null)
        private set
    var staff: Staff? by mutableStateOf(null)
        private set

    /** Bootstrap-dan menyu, kateqoriyalar və masalar (girişdə bir dəfə). */
    var menu: WaiterMenu by mutableStateOf(WaiterMenu.EMPTY)
        private set

    /** Masalar: bootstrap-dakı hamısı, açıq hesabı olanlar lövhədən. İlk lövhə gələnə qədər boşdur. */
    var tables: List<TableCard> by mutableStateOf(emptyList())
        private set

    /** Açılan masanın hesabı (boş masada null). */
    var detail: OrderDetail? by mutableStateOf(null)
        private set

    /** Mətbəxə göndərmə gedir: düymə bağlıdır. */
    var sending: Boolean by mutableStateOf(false)
        private set

    /** Göndərilməmiş səbətlə masadan çıxış soruşulur. */
    var leaving: Boolean by mutableStateOf(false)
        private set

    val cart = WaiterCart()

    /** Menyuda seçilmiş kateqoriya və axtarış: səbətə girib-çıxanda itmir. */
    var menuCategory: Long? by mutableStateOf(null)
    var menuSearch: String by mutableStateOf("")

    /** Menyuda açıq seçim pəncərəsi (variant, əlavə, yarım porsiya): "geri" əvvəl onu bağlayır. */
    var picker: MenuItem? by mutableStateOf(null)

    /** Məhsul köçürmə rejimi (Masalar ekranında hədəf masaya toxunulur). */
    var moving: ItemMove? by mutableStateOf(null)
        private set

    /** "Masanı köçür" rejimi: köçürülən masa. */
    var transferring: TableCard? by mutableStateOf(null)
        private set

    /** Köçürmədə seçilmiş dolu masa: hesabların birləşməsi soruşulur. */
    var merging: TableCard? by mutableStateOf(null)
        private set

    /** Cavabsız ofisiant çağırışları (Masalar ekranında 5 saniyədən bir yoxlanır). */
    var calls: List<WaiterCall> by mutableStateOf(emptyList())
        private set

    /** Rezervlər: seçilmiş gün, o günün siyahısı və açıq forma (yeni rezervdə id null). */
    var reservationDate: String by mutableStateOf(Dates.today())
        private set
    var reservationDay: ReservationDay? by mutableStateOf(null)
        private set
    var reservationDraft: ReservationDraft? by mutableStateOf(null)
    var reservationId: Long? by mutableStateOf(null)
        private set

    /** Rezervlər bölməsi yalnız RESERVATIONS icazəsi ilə (server də `scope:RESERVATIONS` yoxlayır). */
    val canReserve: Boolean get() = staff?.scopes?.contains("RESERVATIONS") == true

    /** Sorğunu icra edir; xətanı vəziyyətə çevirir və null qaytarır. Sonrakı ekranlar da bunu işlədir. */
    suspend fun <T> guarded(block: suspend () -> T): T? {
        running++
        error = null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            screen = WaiterScreen.Pin
            error = e.message
            null
        } catch (e: ApiError) {
            error = e.message
            null
        } catch (e: Offline) {
            error = e.message
            null
        } catch (e: Exception) {
            error = "Gözlənilməz xəta: ${e.message ?: e::class.simpleName}"
            null
        } finally {
            running--
        }
    }

    suspend fun pair(cloud: Boolean, address: String, code: String, name: String) {
        guarded {
            val connection = auth.pair(if (cloud) WaiterAuth.CLOUD_URL else address, code, name)
            shop = connection.shop
            serverLabel = label(connection)
            screen = WaiterScreen.Pin
        }
    }

    suspend fun login(pin: String) {
        guarded {
            val user = auth.login(pin)
            // Başqa işçi daxil olur: əvvəlkinin göndərilməmiş səbəti ona keçmir
            if (staff?.id != user.id) cart.clear()
            staff = user
            menu = WaiterMenu.from(auth.bootstrap)
            printSettings = PrintSettings.from(auth.bootstrap)
            clearModes()
            tables = emptyList()
            notice = null
            screen = WaiterScreen.Tables
        }
    }

    suspend fun logout() {
        guarded { auth.logout() }
        error = null
        notice = null
        staff = null
        tables = emptyList()
        detail = null
        cart.clear()
        clearModes()
        calls = emptyList()
        reservationDay = null
        reservationDraft = null
        screen = WaiterScreen.Pin
    }

    private fun orders(): WaiterOrders = WaiterOrders(auth.api ?: throw SessionExpired())

    /** Lövhəni oxuyur. `quiet` — fon yeniləməsi: xəta ekrana çıxmır (sessiya bitibsə PIN açılır). */
    suspend fun refreshTables(quiet: Boolean = false) {
        if (!quiet) {
            guarded { tables = WaiterOrders.withFreeTables(menu.tables, orders().board()) }
            return
        }
        try {
            tables = WaiterOrders.withFreeTables(menu.tables, orders().board())
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            screen = WaiterScreen.Pin
            error = e.message
        } catch (_: Exception) {
            // Növbəti yeniləmədə yenə cəhd olunur
        }
    }

    fun openTable(table: TableCard) {
        cart.open(table.id)
        detail = null
        notice = null
        error = null
        screen = WaiterScreen.Order(table)
    }

    /**
     * Masanın hesabını təzə lövhədən oxuyur. Ekrandakı kart köhnə ola bilər (açılanda boş idi, sonra başqası sifariş verdi):
     * masa lövhədən yenidən tapılır və ekranın kartı da yenilənir (abunə haqqı qərarı da ondan asılıdır).
     */
    suspend fun loadOrder(table: TableCard) {
        val board = guarded { orders().fetchBoard() } ?: return
        tables = WaiterOrders.withFreeTables(menu.tables, board.tables)
        val fresh = board.tables.firstOrNull { it.id == table.id } ?: table.copy(orderId = null, total = 0, waiter = null, hourly = false)
        when (val current = screen) {
            is WaiterScreen.Order -> if (current.table.id == table.id) screen = WaiterScreen.Order(fresh) else return
            is WaiterScreen.Menu -> if (current.table.id == table.id) screen = WaiterScreen.Menu(fresh) else return
            else -> return
        }
        detail = board.detailForTable(table.id)
    }

    fun openMenu() {
        val table = (screen as? WaiterScreen.Order)?.table ?: return
        screen = WaiterScreen.Menu(table)
    }

    fun backToOrder() {
        picker = null
        val table = (screen as? WaiterScreen.Menu)?.table ?: return
        screen = WaiterScreen.Order(table)
    }

    /** Sistemin "geri" düyməsi: menyu → hesab → masalar. Göndərilməmiş səbət varsa əvvəl soruşulur. */
    fun back(): Boolean = when (screen) {
        is WaiterScreen.Menu -> { if (picker != null) picker = null else backToOrder(); true }
        is WaiterScreen.Order -> {
            if (cart.lines.isNotEmpty()) leaving = true else toTables()
            true
        }
        WaiterScreen.Tables -> if (moving != null || transferring != null) { clearModes(); true } else false
        WaiterScreen.Calls -> { toTables(); true }
        WaiterScreen.Reservations -> { if (reservationDraft != null) reservationDraft = null else toTables(); true }
        WaiterScreen.Printers -> { notice = null; toTables(); true }
        else -> false
    }

    fun stayOnOrder() {
        leaving = false
    }

    /** "Sil və çıx": göndərilməmiş səbət silinir. */
    fun discardAndLeave() {
        leaving = false
        cart.clear()
        toTables()
    }

    fun toTables() {
        error = null
        detail = null
        screen = WaiterScreen.Tables
    }

    /** Səbəti mətbəxə göndərir; uğurdan sonra Masalar ekranı. Sorğu gedərkən təkrar basış nəzərə alınmır. */
    suspend fun send() {
        val table = (screen as? WaiterScreen.Order)?.table ?: return
        if (sending) return
        sending = true
        val result = try {
            guarded { cart.send(orders(), Seating.of(menu.hourlyActive, table)) }
        } finally {
            sending = false
        }
        if (result == null) return
        if (result.duplicate && cart.lines.isNotEmpty()) {
            // İlk sorğu çatıbmış: server yalnız o vaxtkı səbəti qəbul edib, sonradan əlavə olunanlar səbətdə qalır
            loadOrder(table)
            error = DUPLICATE_MESSAGE
            return
        }
        notice = "${table.name}: sifariş mətbəxə getdi"
        detail = null
        screen = WaiterScreen.Tables
        printKitchen(result)
        refreshTables(quiet = true)
    }

    // ---- Köçürmələr (kassanın Kassa.startMoveItem / startTransfer) ----

    /** Hesabdakı məhsulun seçilmiş sayı başqa masaya: Masalar ekranı köçürmə rejimində açılır. */
    fun startMoveItem(line: OrderLine, quantity: Int) {
        val table = (screen as? WaiterScreen.Order)?.table ?: return
        transferring = null
        moving = ItemMove(line.id, line.name, quantity.coerceIn(1, maxOf(1, line.quantity)), detail?.tableId ?: table.id)
        toTables()
    }

    /** Masanın bütün hesabı başqa masaya. */
    fun startTransfer() {
        val table = (screen as? WaiterScreen.Order)?.table ?: return
        moving = null
        transferring = table
        toTables()
    }

    fun clearModes() {
        moving = null
        transferring = null
        merging = null
    }

    /**
     * Masaya toxunuş. Məhsul köçürmədə dolu masa da təsdiqsiz seçilir (hesabına əlavə olunur, kassa kimi);
     * masa köçürmədə dolu masa hesabları birləşdirir, ona görə əvvəl soruşulur. Adi rejimdə masanın hesabı açılır.
     */
    suspend fun tapTable(table: TableCard) {
        val move = moving
        val from = transferring
        when {
            move != null -> if (table.id == move.fromTableId) error = "Məhsul artıq bu masadadır — başqa masa seçin." else moveTo(move, table)
            from != null -> when {
                table.id == from.id -> error = "Bu masa köçürülür — başqa masa seçin."
                table.busy -> merging = table
                else -> transferTo(from, table)
            }
            else -> openTable(table)
        }
    }

    fun cancelMerge() {
        merging = null
    }

    suspend fun confirmMerge() {
        val target = merging ?: return
        val from = transferring ?: return
        merging = null
        transferTo(from, target)
    }

    private suspend fun moveTo(move: ItemMove, target: TableCard) {
        val moved = guarded { orders().moveItem(move.itemId, target.id, move.quantity) } ?: return
        moving = null
        notice = moved.message
        printTransferSlip(moved)
        refreshTables(quiet = true)
    }

    private suspend fun transferTo(from: TableCard, target: TableCard) {
        val moved = guarded { orders().transfer(from.id, target.id) } ?: return
        transferring = null
        notice = moved.message
        printTransferSlip(moved)
        refreshTables(quiet = true)
    }

    // ---- Ofisiant çağırışları ----

    /** Fon yoxlaması: xəta ekrana çıxmır, köhnə siyahı qalır (kassa kimi). Sessiya bitibsə PIN açılır. */
    suspend fun pollCalls() {
        try {
            calls = orders().calls()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            screen = WaiterScreen.Pin
            error = e.message
        } catch (_: Exception) {
            // Növbəti yoxlamada yenə cəhd olunur
        }
    }

    fun openCalls() {
        clearModes()
        error = null
        screen = WaiterScreen.Calls
    }

    /** "Gördüm": çağırışlar hamı üçün bağlanır; siyahıdan dərhal çıxır. */
    suspend fun ackCalls(done: List<WaiterCall>) {
        val ids = done.map { it.id }.toSet()
        calls = calls.filter { it.id !in ids }
        guarded { orders().ack(ids.toList()) }
    }

    // ---- Rezervlər ----

    fun openReservations() {
        if (!canReserve) return
        clearModes()
        error = null
        notice = null
        reservationDraft = null
        reservationDate = Dates.today()
        reservationDay = null
        screen = WaiterScreen.Reservations
    }

    suspend fun loadReservations() {
        val date = reservationDate
        val day = guarded { orders().reservationDay(date) } ?: return
        if (date == reservationDate) reservationDay = day
    }

    suspend fun showReservationsOf(date: String) {
        reservationDate = date
        reservationDay = null
        loadReservations()
    }

    fun newReservation() {
        val (day, time) = Dates.nextHour()
        reservationId = null
        error = null
        reservationDraft = ReservationDraft.new(if (reservationDate == Dates.today()) day else reservationDate, time)
    }

    fun editReservation(reservation: Reservation) {
        reservationId = reservation.id
        error = null
        reservationDraft = reservation.draft()
    }

    suspend fun saveReservation() {
        val draft = reservationDraft ?: return
        if (draft.customerName.isBlank()) {
            error = "Müştərinin adını yazın."
            return
        }
        val message = guarded { orders().saveReservation(reservationId, draft) } ?: return
        notice = message
        reservationDraft = null
        reservationId = null
        loadReservations()
    }

    suspend fun setReservationStatus(reservation: Reservation, status: String) {
        val message = guarded { orders().saveReservation(reservation.id, reservation.draft().copy(status = status)) } ?: return
        notice = message
        loadReservations()
    }

    suspend fun deleteReservation() {
        val id = reservationId ?: return
        guarded { orders().deleteReservation(id) } ?: return
        notice = "Rezerv silindi."
        reservationDraft = null
        reservationId = null
        loadReservations()
    }

    // ---- Çap ----

    /** Printerlər ekranı (Masalar → ⋮ → Printerlər); admin PIN-i istənmir. */
    fun openPrinters() {
        clearModes()
        error = null
        notice = null
        screen = WaiterScreen.Printers
    }

    fun printersSaved() {
        notice = "Printer ayarları saxlanıldı."
    }

    /** "Sınaq" çapı: nəticə Printerlər ekranında görünür. */
    fun testPrint(address: String) {
        notice = null
        if (address.isBlank()) {
            failPrint("Sınaq çapı", "Sınaq çapı: Printer təyin olunmayıb.")
            return
        }
        background("Sınaq çapı") {
            printer.print(address, PrintDoc.Test(printSettings, deviceName, Dates.stamp()))
            notice = "Sınaq çapı göndərildi."
        }
    }

    /** Masanın hesab çeki (kassanın printCheck-i): təzə lövhədən, qəbz printerinə. */
    fun printCheck(table: TableCard) {
        val address = printers.receipt
        if (address.isBlank()) {
            failPrint("Hesab çeki", "Qəbz printeri təyin olunmayıb: Masalar → ⋮ → Printerlər.")
            return
        }
        if (printingCheck) return
        printingCheck = true
        background("Hesab çeki", onDone = { printingCheck = false }) {
            val bill = orders().fetchBoard().billForTable(table.id) ?: throw ApiError(0, "Masanın açıq hesabı yoxdur.")
            printer.print(address, PrintDoc.Check(printSettings, bill, Dates.stamp()))
        }
    }

    /**
     * Mətbəx çeki (kassanın printKitchen-i): sayt "avtomatik mətbəx çeki" deyirsə, cavabdakı hər şöbənin çeki öz printerinə.
     * Kassada çap olunan (`print_at = pos`) şöbələrin çekini yalnız göndərən cihaz çap edir: printeri olmayan şöbə üçün
     * xəbərdarlıq zolağı çıxır (kassanın "Printer təyin olunmayıb"-ı), sifariş isə yerində qalır.
     */
    private fun printKitchen(sent: SentOrder) {
        if (!printSettings.autoPrintKot || sent.printDepartments.isEmpty()) return
        // Heç bir printer yoxdursa çeki serverdən oxumağa ehtiyac yoxdur
        if (!printers.anyConfigured(printSettings.departments)) {
            failPrint(KITCHEN, noPrinter(KITCHEN))
            return
        }
        background(KITCHEN) {
            val ticket = orders().kitchenTicket(sent.orderId, sent.departmentsQuery)
            var failure: PrintFailed? = null
            var missing = false
            ticket.slips.forEach { slip ->
                val address = printers.kitchen(slip.departmentId)
                if (address.isBlank()) {
                    missing = true
                    return@forEach
                }
                // Bir printer alınmasa da o biri şöbələrin çeki çap olunur
                try {
                    printer.print(address, PrintDoc.Kitchen(printSettings, ticket, slip))
                } catch (e: PrintFailed) {
                    failure = e
                }
            }
            failure?.let { throw it }
            if (missing) throw MissingPrinter(noPrinter(KITCHEN))
        }
    }

    /** Köçürmədən sonra mətbəxə köçürmə çeki (kassanın printTransferSlip-i); serverin xətası köçürməni dayandırmır və göstərilmir. */
    private fun printTransferSlip(moved: Moved) {
        val query = moved.slipQuery ?: return
        val address = printers.kitchen(null)
        if (address.isBlank()) {
            failPrint(TRANSFER, noPrinter(TRANSFER))
            return
        }
        background(TRANSFER, ignoreServerErrors = true) {
            printer.print(address, PrintDoc.Transfer(printSettings, orders().transferSlip(query)))
        }
    }

    private val printJobs = mutableListOf<Job>()

    /**
     * Çap fonda gedir: ekran dəyişəndə dayanmır, sifarişi və köçürməni geri qaytarmır. Alınmasa [printError] zolağı çıxır.
     * Sessiya bitibsə də PIN ekranı açılmır — yalnız mesaj.
     */
    private fun background(label: String, ignoreServerErrors: Boolean = false, onDone: () -> Unit = {}, block: suspend () -> Unit) {
        printJobs.removeAll { it.isCompleted }
        printJobs += printScope.launch {
            try {
                block()
                // Uğurlu çap yalnız öz növünün köhnə xətasını silir: başqa çekin görülməmiş xətası qalır
                if (printErrorLabel == label) dismissPrintError()
            } catch (e: CancellationException) {
                throw e
            } catch (e: MissingPrinter) {
                failPrint(label, e.message.orEmpty())
            } catch (e: PrintFailed) {
                failPrint(label, "$label: ${e.message}")
            } catch (e: ApiError) {
                if (!ignoreServerErrors) failPrint(label, "$label: ${e.message}")
            } catch (e: Exception) {
                failPrint(label, "$label: ${e.message ?: e::class.simpleName}")
            } finally {
                onDone()
            }
        }
    }

    /** Hansı çapın xətası zolaqdadır (eyni növ çap alınanda silinir). */
    private var printErrorLabel: String? by mutableStateOf(null)

    private fun failPrint(label: String, message: String) {
        printErrorLabel = label
        printError = message
    }

    /** Çap xətası zolağı bağlanır (toxunanda). */
    fun dismissPrintError() {
        printError = null
        printErrorLabel = null
    }

    /** Çek üçün printer yazılmayıb (kassanın "Printer təyin olunmayıb"-ı). */
    private class MissingPrinter(message: String) : Exception(message)

    private fun noPrinter(label: String) = "$label çap olunmadı: printer təyin olunmayıb (Masalar → ⋮ → Printerlər)"

    /** Fon çaplarının bitməsini gözləyir (testlər üçün). */
    internal suspend fun awaitPrinting() {
        printJobs.toList().joinAll()
    }

    // ---- Bağlantı ----

    /** "Bağlantını dəyiş": işçi çıxır, saxlanmış qoşulma silinir, qoşma ekranı açılır (yeni kod lazımdır). */
    suspend fun changeConnection() {
        logout()
        store.clear()
        shop = ""
        serverLabel = ""
        error = null
        screen = WaiterScreen.Pair
    }

    companion object {
        const val DUPLICATE_MESSAGE = "Əvvəlki göndəriş artıq qəbul olunub. Yeni məhsulları yenidən göndərin."
        private const val KITCHEN = "Mətbəx çeki"
        private const val TRANSFER = "Köçürmə çeki"
    }

    private fun label(connection: Connection) = if (connection.viaHub) "Windows kassa" else "alfapos.app"
}

internal object Palette {
    val Brand50 = Color(0xFFF0F7EE)
    val Brand100 = Color(0xFFDCEFD6)
    val Brand500 = Color(0xFF4F9A3F)
    val Brand600 = Color(0xFF3D7C30)
    val Brand700 = Color(0xFF326228)
    val Ink = Color(0xFF1F2A1D)
    val Zinc50 = Color(0xFFFAFAFA)
    val Zinc100 = Color(0xFFF4F4F5)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc500 = Color(0xFF71717A)
    val Zinc700 = Color(0xFF3F3F46)
    val Red50 = Color(0xFFFEF2F2)
    val Red600 = Color(0xFFDC2626)
    val Pink300 = Color(0xFFFCA5A5)
    val Amber50 = Color(0xFFFFFBEB)
    val Amber700 = Color(0xFFB45309)
    val Page = Color(0xFFF6F7F5)
}

internal fun money(cents: Long): String = Money.format(cents) + " ₼"

@Composable
fun WaiterApp(state: WaiterState) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.Brand500,
            onPrimary = Color.White,
            secondary = Palette.Brand600,
            background = Palette.Page,
            surface = Color.White,
            onSurface = Palette.Ink,
            error = Palette.Red600,
        ),
    ) {
        when (val screen = state.screen) {
            WaiterScreen.Pair -> PairScreen(state)
            WaiterScreen.Pin -> PinScreen(state)
            WaiterScreen.Tables -> TablesScreen(state)
            is WaiterScreen.Order -> OrderScreen(state, screen.table)
            is WaiterScreen.Menu -> MenuScreen(state, screen.table)
            WaiterScreen.Calls -> CallsScreen(state)
            WaiterScreen.Reservations -> ReservationsScreen(state)
            WaiterScreen.Printers -> PrinterSettingsScreen(state)
        }
    }
}

/** Telefon başlığı (kassanın PhoneHeader-i): geri, ad, alt sətir, sağda düymələr. */
@Composable
internal fun PhoneHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(Color.White).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", onClick = onBack) else Box(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Ink)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun PhoneIcon(icon: ImageVector, label: String, tint: Color = Palette.Zinc700, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint) }
}

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand500), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (icon != null) Icon(icon, null, modifier = Modifier.padding(end = 8.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SecondaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (danger) Palette.Red600.copy(alpha = 0.4f) else Palette.Zinc200),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = if (danger) Palette.Red600 else Palette.Ink),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = if (danger) Palette.Red600 else Palette.Brand600, modifier = Modifier.padding(end = 6.dp))
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (active) Palette.Brand500 else Color.White)
            .border(1.dp, if (active) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (active) Color.White else Palette.Zinc700, maxLines = 1)
    }
}

/** Ekranın yuxarısındakı mesaj: xəta qırmızı, uğur yaşıl. `onDismiss` varsa toxunanda bağlanır. */
@Composable
internal fun Banner(text: String, error: Boolean, tag: String = if (error) "error" else "notice", onDismiss: (() -> Unit)? = null) {
    Text(
        text, color = if (error) Palette.Red600 else Palette.Brand700, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (error) Palette.Red50 else Palette.Brand50)
            .let { if (onDismiss != null) it.clickable(onClickLabel = "Bağla", onClick = onDismiss) else it }.padding(12.dp).testTag(tag),
    )
}

/** İlk açılış: telefon 6 rəqəmli kodla alfapos.app-a və ya Windows kassaya (şəbəkədə) qoşulur. */
@Composable
fun PairScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    var cloud by remember { mutableStateOf(true) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(state.deviceName) }

    Box(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("AlfaPOS Ofisiant", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Palette.Brand700)
            Text("Telefonu restoranın kassasına qoşun. Bu bir dəfə edilir.", color = Palette.Zinc500, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            ModeCard(
                Icons.Filled.Cloud, "alfapos.app (bulud)",
                "Restoranda Windows kassa yoxdur. Kod saytda: Ayarlar → Android kassalar.",
                cloud,
            ) { cloud = true }
            ModeCard(
                Icons.Filled.Computer, "Windows kassa (şəbəkə)",
                "Restoranda AlfaPOS Windows kassası var. Kod kassada: Ayarlar → Əlavə kassalar.",
                !cloud,
            ) { cloud = false }
            if (!cloud) {
                Field(address, { address = it }, "Windows kassanın ünvanı", "pair_address", placeholder = "192.168.1.10", keyboard = KeyboardType.Uri)
            }
            Field(code, { code = it.filter(Char::isDigit).take(6) }, "Qoşma kodu (6 rəqəm)", "pair_code", keyboard = KeyboardType.Number)
            Field(name, { name = it.take(60) }, "Bu telefonun adı", "pair_name", placeholder = "Məs. Ofisiant Nicat")
            state.error?.let {
                Text(it, color = Palette.Red600, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("pair_error"))
            }
            Button(
                onClick = { scope.launch { state.pair(cloud, address, code, name) } },
                enabled = !state.busy && code.length == 6,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand500),
            ) {
                Text(if (state.busy) "Qoşulur..." else "Qoşul", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, text: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) Palette.Brand50 else Color.White)
            .clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = if (active) Palette.Brand600 else Palette.Zinc400, modifier = Modifier.size(32.dp))
        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = if (active) Palette.Brand700 else Palette.Ink)
        Text(text, fontSize = 14.sp, color = Palette.Zinc500)
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth().testTag(tag), singleLine = true,
        placeholder = placeholder?.let { { Text(it, color = Palette.Zinc400) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
            focusedContainerColor = Color.White, unfocusedContainerColor = Palette.Zinc50,
        ),
    )
}

/** Tünd fonda 4 rəqəmli PIN (kassanın kilid ekranı kimi). Xəta olanda nöqtələr sıfırlanır. */
@Composable
fun PinScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    LaunchedEffect(state.error, state.busy) { if (!state.busy) pin = "" }

    Box(Modifier.fillMaxSize().background(Palette.Ink).systemBarsPadding()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                state.shop.ifBlank { "AlfaPOS" }, fontSize = 26.sp, fontWeight = FontWeight.Black, color = Color.White,
                textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Text(
                state.deviceName + " · " + state.serverLabel, fontSize = 13.sp, color = Color.White.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(0.5f))
            Column(Modifier.widthIn(max = 380.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PIN kodunuzu daxil edin", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(4) { i ->
                        Box(Modifier.size(18.dp).clip(CircleShape).background(if (i < pin.length) Color.White else Color.White.copy(alpha = 0.2f)))
                    }
                }
                Text(
                    state.error ?: " ", color = Palette.Pink300, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 10.dp).height(48.dp),
                )
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "<").chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        row.forEach { key ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1.35f).clip(RoundedCornerShape(18.dp))
                                    .background(if (key == "C" || key == "<") Color.Transparent else Color.White.copy(alpha = 0.1f))
                                    .clickable(enabled = !state.busy) {
                                        when (key) {
                                            "C" -> pin = ""
                                            "<" -> pin = pin.dropLast(1)
                                            else -> if (pin.length < 4) {
                                                pin += key
                                                if (pin.length == 4) scope.launch { state.login(pin) }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                when (key) {
                                    "<" -> Icon(Icons.AutoMirrored.Filled.Backspace, "Sil", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(30.dp))
                                    "C" -> Text("Təmizlə", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f))
                                    else -> Text(key, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("v${state.appVersion} · Kvadrat LLC", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.4f))
        }
        PinMenu(state, Modifier.align(Alignment.TopEnd).padding(4.dp))
    }
}

/** PIN ekranının menyusu: "Bağlantını dəyiş" — təsdiqdən sonra telefon restorandan ayrılır, qoşma ekranı açılır. */
@Composable
private fun PinMenu(state: WaiterState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Box(modifier) {
        PhoneIcon(Icons.Filled.MoreVert, "Menyu", tint = Color.White.copy(alpha = 0.7f)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Color.White) {
            DropdownMenuItem(
                text = { Text("Bağlantını dəyiş", fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.Filled.LinkOff, null, tint = Palette.Zinc700) },
                onClick = { open = false; confirm = true },
            )
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Bağlantını dəyiş", fontWeight = FontWeight.Black) },
            text = { Text("Telefon restorandan ayrılacaq. Yenidən qoşmaq üçün yeni kod lazımdır.", fontSize = 16.sp) },
            confirmButton = {
                TextButton(onClick = { confirm = false; scope.launch { state.changeConnection() } }) {
                    Text("Ayrıl", color = Palette.Red600, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Ləğv et", fontSize = 16.sp) } },
            containerColor = Color.White,
        )
    }
}

