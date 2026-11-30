package app.alfapos.shared.waiter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.print.Bill
import app.alfapos.shared.print.BillLine
import app.alfapos.shared.print.KitchenTicket
import app.alfapos.shared.print.TransferInfo
import app.alfapos.shared.utcOffsetMinutes
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Məhsulun variantı və ya əlavəsi (bootstrap `variants` / `addons`): qiymət qəpiklə. */
data class Option(val id: Long, val name: String, val price: Long)

/**
 * Menyunun məhsulu (bootstrap `items`): qiymət qəpiklə. `halfPrice` yalnız "portions" modulunda gəlir (server özü süzür).
 * Variantı, əlavəsi və ya yarım porsiyası olan məhsul seçim pəncərəsi ilə əlavə olunur (kassanın ItemPicker-i).
 */
data class MenuItem(
    val id: Long, val name: String, val price: Long, val categoryId: Long?, val soldOut: Boolean = false,
    val halfPrice: Long? = null, val variants: List<Option> = emptyList(), val addons: List<Option> = emptyList(),
) {
    val needsPicker: Boolean get() = variants.isNotEmpty() || addons.isNotEmpty() || halfPrice != null

    /** MenuItem::halfPriceFor: yarım porsiya tam qiymətlə eyni nisbətdə (variantda da). */
    fun halfPriceFor(full: Long): Long = if (price > 0 && halfPrice != null) ratio(full, halfPrice, price) else 0

    /** Bir ədədin qiyməti: variant (yoxsa əsas qiymət), yarım porsiya, üstəgəl əlavələr. */
    fun unitPrice(variant: Option?, addons: List<Option>, half: Boolean): Long {
        val full = variant?.price ?: price
        return (if (half && halfPrice != null) halfPriceFor(full) else full) + addons.sumOf { it.price }
    }

    /** value × numerator / denominator, HALF_UP (kassanın BigDecimal hesabı kimi; qiymətlər mənfi olmur). */
    private fun ratio(value: Long, numerator: Long, denominator: Long): Long = (2 * value * numerator + denominator) / (2 * denominator)
}

data class MenuCategory(val id: Long, val name: String)

/** Biznes lunch dəstinin yeməyi (bootstrap `lunches.*.dishes`): qiymət yalnız məlumat üçündür. */
data class LunchDish(val id: Long, val name: String, val price: Long)

/**
 * Biznes lunch dəsti (bootstrap `lunches`, kassanın Lunch-u). Server yalnız bu gün təklif olunan, açıq dəstləri verir
 * (BusinessLunch::isOfferedOn); satış saatı (`from`/`until`, "HH:mm") telefonda yoxlanır, kassanın onSaleNow-u kimi.
 */
data class Lunch(val id: Long, val name: String, val price: Long, val from: String?, val until: String?, val dishes: List<LunchDish>) {
    /** `time` — "HH:mm"; sərhədlər daxildir, boş sərhəd məhdudiyyət deyil. */
    fun onSaleAt(time: String): Boolean = (from.isNullOrEmpty() || from <= time) && (until.isNullOrEmpty() || time <= until)
}

/** Zalın masası (bootstrap `tables`): `zone` — mərtəbə / zal. */
data class DiningTable(val id: Long, val name: String, val zone: String?, val seats: Int)

/**
 * Daxil olandan sonra `native/bootstrap` cavabından ofisiantın menyusu (kassanın PosData-sı kimi).
 * Gizlədilmiş və çəki ilə satılan məhsullar göstərilmir: telefonda tərəzi yoxdur. Biznes lunch dəstləri (`lunches`)
 * yalnız "business_lunch" modulu açıq olanda oxunur (kassanın hasModule yoxlaması).
 */
class WaiterMenu(
    val items: List<MenuItem>, val categories: List<MenuCategory>, val tables: List<DiningTable>,
    /** Zalda abunə haqqı aktivdir (bootstrap `hourly` doludur, PosController: hourlyBillingActive). */
    val hourlyActive: Boolean = false,
    val lunches: List<Lunch> = emptyList(),
) {
    /** Bu saatda ("HH:mm") satılan dəstlər. */
    fun lunchesOnSale(time: String): List<Lunch> = lunches.filter { it.onSaleAt(time) }

    companion object {
        val EMPTY = WaiterMenu(emptyList(), emptyList(), emptyList())

        private fun options(list: J) = list.items.map { Option(it["id"].long, it["title"].str.orEmpty(), it["price"].cents) }

        fun from(bootstrap: J) = WaiterMenu(
            items = bootstrap["items"].items.filter { it["enabled"].bool && !it["sold_by_weight"].bool }.map {
                val stock = it["stock"]
                MenuItem(
                    it["id"].long, it["title"].str.orEmpty(), it["price"].cents, it["category_id"].longOrNull,
                    soldOut = (!stock.isNull && stock.double <= 0.0) || it["out_ingredients"].items.isNotEmpty(),
                    halfPrice = it["half_price"].centsOrNull, variants = options(it["variants"]), addons = options(it["addons"]),
                )
            },
            categories = bootstrap["categories"].items.map { MenuCategory(it["id"].long, it["title"].str.orEmpty()) },
            tables = bootstrap["tables"].items.map {
                DiningTable(it["id"].long, it["title"].str.orEmpty(), it["floor"].str, maxOf(1, it["seats"].long.toInt()))
            },
            hourlyActive = !bootstrap["hourly"].isNull,
            lunches = if (bootstrap["meta"]["modules"].items.none { it.str == "business_lunch" }) emptyList() else bootstrap["lunches"].items.map { l ->
                Lunch(
                    l["id"].long, l["title"].str.orEmpty(), l["price"].cents, l["from"].str, l["until"].str,
                    l["dishes"].items.map { LunchDish(it["id"].long, it["title"].str.orEmpty(), it["price"].cents) },
                )
            },
        )
    }
}

/**
 * Masalar ekranının kartı: `orderId` — açıq hesabın ilk sifarişi (boş masada null), `total` — ödəniləcək məbləğ,
 * `hourly` — açıq hesab abunə haqqı ilədir (lövhədə qrupun `hourly`-si doludur).
 */
data class TableCard(
    val id: Long, val name: String, val zone: String?, val orderId: Long?, val total: Long, val waiter: String?,
    val hourly: Boolean = false,
) {
    val busy: Boolean get() = orderId != null
}

/**
 * Sifarişin abunə haqqı (kassanın orderBody-si: `hourly`, `guest_count`; Kassa.kt hourlyApplies / loadTableGroup).
 * Abunə tenant-da aktivdirsə və masa boşdursa (yeni hesab saatla açılır) və ya masanın açıq hesabı artıq saatladırsa gedir.
 * Kassa kimi: abunə gedəndə `guest_count` həmişə 1-dir (boş masada da, saatla açılmış dolu masaya əlavədə də;
 * server əlavədə bunu yeni gələn 1 nəfər kimi sayır). Abunə yoxdursa null.
 */
data class Seating(val hourly: Boolean, val guestCount: Int?) {
    companion object {
        val NONE = Seating(false, null)

        fun of(hourlyActive: Boolean, table: TableCard): Seating {
            val hourly = hourlyActive && (!table.busy || table.hourly)
            return Seating(hourly, if (hourly) 1 else null)
        }
    }
}

/**
 * Səbətin sətri. Serverə kassanın CartLine.payload()-u ilə eyni sahələr gedir: `menu_item_id`, `quantity`, `is_half`,
 * `addon_ids`, `variant_id`, `notes`. `name` və `price` (bir ədədin qiyməti) yalnız ekran üçündür: qiyməti server hesablayır.
 * Biznes lunch sətrində `menuItemId` null-dur, `lunch` və çıxarılan yeməklər (`excluded`) gedir; qiymət dəstin qiymətidir.
 */
data class CartLine(
    val menuItemId: Long?, val name: String, val quantity: Int, val price: Long, val notes: String,
    val variant: Option? = null, val addons: List<Option> = emptyList(), val half: Boolean = false,
    val lunch: Lunch? = null, val excluded: List<Long> = emptyList(),
) {
    val total: Long get() = price * quantity

    /** Variant, yarım porsiya, əlavələr; lunch-da qalan yeməklər (kassanın CartLine.subtitle-ı). */
    val subtitle: String?
        get() = if (lunch != null) lunch.dishes.filter { it.id !in excluded }.joinToString(", ") { it.name } else buildList {
            variant?.let { add(it.name) }
            if (half) add("Yarım porsiya")
            addons.forEach { add("+ ${it.name}") }
        }.takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** pos.js add açarı: eyni seçim və eyni qeyd bir sətirdə toplanır (lunch: eyni dəst, eyni çıxarılan yeməklər). */
    fun sameAs(other: CartLine): Boolean {
        if (notes != other.notes || (lunch == null) != (other.lunch == null)) return false
        if (lunch != null) return lunch.id == other.lunch!!.id && excluded.sorted() == other.excluded.sorted()
        return menuItemId == other.menuItemId && variant?.id == other.variant?.id &&
            half == other.half && addons.map { it.id }.sorted() == other.addons.map { it.id }.sorted()
    }

    fun payload(): Map<String, Any?> = if (lunch != null) {
        // Kassanın lunch qolu ilə eyni açarlar və sıra
        buildMap {
            put("menu_item_id", null)
            put("business_lunch_id", lunch.id)
            put("excluded_item_ids", excluded)
            put("is_half", false)
            put("addon_ids", emptyList<Long>())
            put("quantity", quantity)
            if (notes.isNotBlank()) put("notes", notes.trim())
        }
    } else {
        buildMap {
            put("menu_item_id", menuItemId)
            put("quantity", quantity)
            put("is_half", half)
            put("addon_ids", addons.map { it.id })
            variant?.let { put("variant_id", it.id) }
            if (notes.isNotBlank()) put("notes", notes.trim())
        }
    }
}

/**
 * Göndərişin nəticəsi: `duplicate` — server bu `client_uuid`-i əvvəl qəbul edib, yeni sifariş yaratmayıb.
 * `printDepartments` — kassada çap olunan şöbələr (cavabın `print_departments`-i; null — şöbəsiz, "0" kimi gedir).
 */
data class SentOrder(val orderId: Long, val duplicate: Boolean, val printDepartments: List<Long?> = emptyList()) {
    /** native/orders/{id}/kitchen?departments=... üçün (kassanın printKitchen-i). */
    val departmentsQuery: String get() = printDepartments.joinToString(",") { it?.toString() ?: "0" }
}

/** Köçürmənin nəticəsi: serverin mesajı və köçürmə çekinin sorğusu (`slip_url`-in `?`-dən sonrakı hissəsi). */
data class Moved(val message: String, val slipQuery: String?)

/** Masada artıq verilmiş məhsul (orders.board): `detail` — variant və əlavələr, `status` — mətbəx statusunun adı. */
data class OrderLine(
    val id: Long, val name: String, val detail: String?, val quantity: Int, val total: Long, val notes: String?,
    val status: String?, val cancelled: Boolean,
)

/** Masanın açıq hesabı: bütün ödənilməmiş sifarişlərin məhsulları bir siyahıda. */
data class OrderDetail(
    val tableId: Long?, val title: String, val orderIds: List<Long>, val lines: List<OrderLine>, val total: Long,
    val since: String?, val waiter: String?,
)

/** Bir oxunuşda lövhə: açıq hesabı olan masaların kartları və hər qrupun hesabı. */
class Board(val tables: List<TableCard>, private val groups: List<J>) {
    /** Masanın açıq hesabı; masa boşdursa null. */
    fun detailForTable(tableId: Long): OrderDetail? =
        groups.firstOrNull { it["is_table"].bool && tableIdOf(it) == tableId && it["unpaid_ids"].items.isNotEmpty() }?.let(::detail)

    /**
     * Masanın hesab çeki (kassanın Documents.check-i): ödənilməmiş sifarişlərin ləğv olunmamış məhsulları,
     * abunə haqqı, çatdırılma haqqı, depozitə qədər fərq və ödəniləcək cəm. Masa boşdursa null.
     */
    fun billForTable(tableId: Long): Bill? {
        val group = groups.firstOrNull { it["is_table"].bool && tableIdOf(it) == tableId && it["unpaid_ids"].items.isNotEmpty() } ?: return null
        val unpaid = group["orders"].items.filter { it["payment_status"].str != "paid" }
        val delivery = unpaid.firstOrNull { !it["delivery"].isNull && !it["delivery"]["address"].str.isNullOrBlank() }?.get("delivery")
        return Bill(
            title = group["title"].str.orEmpty(),
            lines = unpaid.flatMap { order ->
                order["items"].items.filter { it["status"].str != "cancelled" }.map {
                    BillLine(it["title"].str.orEmpty(), it["variant"].str?.takeIf { v -> v.isNotBlank() }, it["gift"].bool, it["qty"].long, it["price"].cents, it["total"].cents)
                }
            },
            hourly = if (group["hourly"].isNull) 0 else group["hourly"]["amount"].cents,
            deliveryFee = unpaid.sumOf { it["delivery"]["fee"].cents },
            depositTopup = group["deposit_topup"].cents,
            due = group["due"].cents,
            deliveryAddress = delivery?.get("address")?.str,
            deliveryPhone = delivery?.get("phone")?.str?.takeIf { it.isNotBlank() },
        )
    }

    /** Sifarişin aid olduğu qrupun hesabı. */
    fun detailForOrder(orderId: Long): OrderDetail? =
        groups.firstOrNull { g -> g["orders"].items.any { it["id"].long == orderId } }?.let(::detail)

    private fun detail(group: J): OrderDetail {
        val orders = group["orders"].items
        return OrderDetail(
            tableId = if (group["is_table"].bool) tableIdOf(group) else null,
            title = group["title"].str.orEmpty(),
            orderIds = group["unpaid_ids"].items.map { it.long },
            lines = orders.flatMap { order ->
                order["items"].items.map { i ->
                    OrderLine(
                        id = i["id"].long, name = i["title"].str.orEmpty(),
                        detail = listOfNotNull(i["variant"].str, i["addons"].str).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
                        quantity = i["qty"].long.toInt(), total = i["total"].cents, notes = i["notes"].str?.takeIf { it.isNotBlank() },
                        status = i["status_label"].str, cancelled = i["status"].str == "cancelled",
                    )
                }
            },
            total = group["due"].cents,
            since = orders.firstOrNull()?.get("time")?.str,
            waiter = orders.firstNotNullOfOrNull { it["waiter"].str },
        )
    }

    companion object {
        /** Qrupun açarı "t<masa id>"; oxunmayan açar null olur (sıfırıncı "xəyali" masa yaranmır). */
        fun tableIdOf(group: J): Long? = group["key"].str?.takeIf { it.startsWith("t") }?.drop(1)?.toLongOrNull()

        fun from(raw: J): Board {
            val groups = raw.items
            val tables = groups.filter { it["is_table"].bool && it["unpaid_ids"].items.isNotEmpty() }.mapNotNull { group ->
                val id = tableIdOf(group) ?: return@mapNotNull null
                TableCard(
                    id = id,
                    name = group["title"].str.orEmpty(),
                    zone = group["floor"].str,
                    orderId = group["unpaid_ids"][0].long,
                    total = group["due"].cents,
                    waiter = group["orders"].items.firstNotNullOfOrNull { it["waiter"].str },
                    hourly = !group["hourly"].isNull,
                )
            }
            return Board(tables, groups)
        }
    }
}

/**
 * Masadan ofisiant çağırışı (QR menyu; serverdə WaiterCalls::pendingFor). `id` sətirdir: server ack-da `ids.*`-i
 * sətir kimi yoxlayır. `minutes` — neçə dəqiqədir gözləyir.
 */
data class WaiterCall(val id: String, val tableId: Long?, val title: String, val floor: String?, val time: String, val minutes: Long)

/** Başqa masaya köçürülən məhsul (kassanın ItemMove-u): seçilən say, mənbə masa. */
data class ItemMove(val itemId: Long, val title: String, val quantity: Int, val fromTableId: Long?)

/** Rezervin statusları (Reservation::STATUSES, kassanın STATUSES-i). */
val RESERVATION_STATUSES = listOf("booked" to "Rezerv", "arrived" to "Gəldi", "cancelled" to "Ləğv")

/** Rezerv (dashboard/reservations): `date` və `time` telefonun yerli vaxtı ilə, `table` — "Zal · Masa 3". */
data class Reservation(
    val id: Long, val customerName: String, val phone: String?, val tableId: Long?, val table: String?,
    val date: String, val time: String, val people: Int, val status: String, val notes: String?,
) {
    val tableLabel: String get() = table ?: "masa seçilməyib"

    /** Serverin vaxtı oxundu (oxunmayanda status dəyişikliyi boş `reserved_at` göndərməsin). */
    val hasTime: Boolean get() = date.isNotBlank() && time.isNotBlank()

    /** PUT tam forma gözləyir: status dəyişəndə qalan sahələr olduğu kimi gedir. */
    fun draft() = ReservationDraft(customerName, phone.orEmpty(), tableId, date, time, people, status, notes.orEmpty())
}

/** Masanın gələcək rezervi (plan → reservations): toqquşma xəbərdarlığı üçün. */
data class Booking(val id: Long, val date: String, val time: String, val name: String)

/** Rezerv formasında seçilən masa (plan). */
data class ReservationTable(val id: Long, val label: String, val seats: Int, val bookings: List<Booking>)

/** Günün rezervləri və masa planı. */
data class ReservationDay(val reservations: List<Reservation>, val tables: List<ReservationTable>)

/** Rezerv forması (kassanın ReservationForm-unun gövdəsi). */
data class ReservationDraft(
    val customerName: String, val phone: String, val tableId: Long?, val date: String, val time: String,
    val people: Int, val status: String, val notes: String,
) {
    fun payload(): Map<String, Any?> = mapOf(
        "customer_name" to customerName.trim(),
        "phone" to phone.trim().ifBlank { null },
        "store_table_id" to tableId,
        "reserved_at" to "$date $time",
        "people" to people,
        "status" to status,
        "notes" to notes.trim().ifBlank { null },
    )

    /** Eyni masada həmin gün ±2 saat ərzində başqa rezerv (kassa kimi). */
    fun clash(table: ReservationTable?, selfId: Long?): Booking? = table?.bookings?.firstOrNull {
        it.id != selfId && it.date == date && kotlin.math.abs(Dates.minutes(it.time) - Dates.minutes(time)) < 120
    }

    companion object {
        fun new(date: String, time: String) = ReservationDraft("", "", null, date, time, 2, "booked", "")
    }
}

/**
 * Ofisiantın sifariş sorğuları (kassanın Kassa.kt protokolu): masaların vəziyyəti `dashboard/orders/board`-dan,
 * mətbəxə göndərmə `dashboard/pos/orders` (action=kitchen). Serverdə ayrıca `dashboard/orders/{id}` yoxdur:
 * kassa da masanın hesabını lövhədəki qrupdan götürür, ona görə [order] lövhəni oxuyur.
 * `offsetMinutes` — telefonun saat qurşağı (rezervlərin UTC vaxtını yerliyə çevirmək üçün; testdə sabit).
 */
class WaiterOrders(private val api: ApiClient, private val offsetMinutes: (Long) -> Int = ::utcOffsetMinutes) {
    /** Məhsulun (və ya bir hissəsinin) başqa masaya köçürülməsi; dolu masada həmin hesaba əlavə olunur. */
    suspend fun moveItem(itemId: Long, toTableId: Long, quantity: Int): Moved =
        moved(api.post("dashboard/orders/items/$itemId/move", mapOf("to_table_id" to toTableId, "quantity" to quantity)))

    /** Masanın bütün açıq hesabı başqa masaya keçir (dolu masada hesablar birləşir). */
    suspend fun transfer(fromTableId: Long, toTableId: Long): Moved =
        moved(api.post("dashboard/orders/transfer", mapOf("from_table_id" to fromTableId, "to_table_id" to toTableId)))

    private fun moved(response: J) = Moved(
        response["message"].str ?: "Köçürüldü.",
        response["slip_url"].str?.substringAfter('?', "")?.takeIf { it.isNotBlank() },
    )

    /** Mətbəx çeki (kassanın printKitchenTickets-i): `departments` — "5,0" kimi; null — bütün şöbələr bir çekdə. */
    suspend fun kitchenTicket(orderId: Long, departments: String?): KitchenTicket =
        KitchenTicket.from(api.get("native/orders/$orderId/kitchen" + (departments?.let { "?departments=$it" } ?: "")))

    /** Köçürmə çeki: sorğu köçürmə cavabının `slip_url`-indən (`ids=...`). */
    suspend fun transferSlip(query: String): TransferInfo = TransferInfo.from(api.get("native/transfer-slip?$query"))

    /** Cavabsız çağırışlar (bu işçinin masaları). */
    suspend fun calls(): List<WaiterCall> = api.get("dashboard/waiter-calls")["calls"].items.map {
        WaiterCall(it["id"].str.orEmpty(), it["table_id"].longOrNull, it["title"].str.orEmpty(), it["floor"].str, it["time"].str.orEmpty(), it["minutes"].long)
    }

    /** Çağırışları hamı üçün bağlayır (başqa cihazlarda növbəti yoxlamada itir). */
    suspend fun ack(ids: List<String>) {
        if (ids.isNotEmpty()) api.post("dashboard/waiter-calls/ack", mapOf("ids" to ids))
    }

    suspend fun reservations(date: String): List<Reservation> = reservationDay(date).reservations

    /** Günün rezervləri (server səhifəsi 30-dur — bir gün üçün kifayətdir) və masa planı. */
    suspend fun reservationDay(date: String): ReservationDay {
        val data = api.page("dashboard/reservations?date=$date")
        val reservations = data["reservations"]["data"].items.map { r ->
            val (day, time) = Dates.local(r["reserved_at"].str, offsetMinutes) ?: ("" to "")
            val table = r["table"]
            Reservation(
                id = r["id"].long, customerName = r["customer_name"].str.orEmpty(), phone = r["phone"].str?.takeIf { it.isNotBlank() },
                tableId = r["store_table_id"].longOrNull,
                table = table["title"].str?.let { title -> table["floor"].str?.takeIf { it.isNotBlank() }?.let { "$it · $title" } ?: title },
                date = day, time = time, people = r["people"].long.toInt(), status = r["status"].str ?: "booked",
                notes = r["notes"].str?.takeIf { it.isNotBlank() },
            )
        }
        val tables = data["plan"].items.map { t ->
            ReservationTable(
                t["id"].long, t["label"].str ?: t["title"].str.orEmpty(), t["seats"].long.toInt(),
                t["reservations"].items.map { Booking(it["id"].long, it["date"].str.orEmpty(), it["time"].str.orEmpty(), it["name"].str.orEmpty()) },
            )
        }
        return ReservationDay(reservations, tables)
    }

    /** Yeni rezerv (POST) və ya dəyişiklik (PUT). Serverin mesajı. */
    suspend fun saveReservation(id: Long?, draft: ReservationDraft): String {
        val response = if (id == null) api.post("dashboard/reservations", draft.payload()) else api.put("dashboard/reservations/$id", draft.payload())
        return response["message"].str ?: if (id == null) "Rezerv əlavə edildi." else "Rezerv yeniləndi."
    }

    suspend fun deleteReservation(id: Long) {
        api.delete("dashboard/reservations/$id")
    }

    suspend fun fetchBoard(): Board = Board.from(api.get("dashboard/orders/board"))

    /** Açıq hesabı olan masalar. Masasız (özü aparır, çatdırılma) sifarişlər buraya düşmür. */
    suspend fun board(): List<TableCard> = fetchBoard().tables

    /** Sifarişin aid olduğu masanın (qrupun) bütün açıq hesabı. */
    suspend fun order(orderId: Long): OrderDetail =
        fetchBoard().detailForOrder(orderId) ?: throw ApiError(404, "Sifariş tapılmadı. Hesab bağlanmış ola bilər.")

    /**
     * Masaya yeni sifariş mətbəxə gedir. `clientUuid` təkrar göndərişdə eyni qalır: cavab itsə də server
     * (PosController::store) ikinci sifariş yaratmır, əvvəlkini `duplicate:true` ilə qaytarır.
     */
    suspend fun send(tableId: Long, lines: List<CartLine>, notes: String, clientUuid: String, seating: Seating = Seating.NONE): SentOrder {
        val response = api.post(
            "dashboard/pos/orders",
            mapOf(
                "action" to "kitchen",
                "cart" to lines.map { it.payload() },
                "delivery_type" to "dinein",
                "customer_id" to null,
                "store_table_id" to tableId,
                "discount_type" to null,
                "discount_value" to 0,
                "no_service_charge" to false,
                // Server `hourly` olmayanda true götürür: həmişə açıq göndərilir
                "hourly" to seating.hourly,
                "guest_count" to seating.guestCount,
                "notes" to notes.trim().ifBlank { null },
                "draft_id" to null,
                "payment_type_id" to null,
                "client_uuid" to clientUuid,
            ),
        )
        val id = response["order"]["id"].longOrNull ?: throw ApiError(0, "Serverin cavabı oxunmadı.")
        return SentOrder(id, response["duplicate"].bool, response["print_departments"].items.map { it["id"].longOrNull })
    }

    companion object {
        /** Bootstrap-dakı bütün masalar; açıq hesabı olanlar lövhədən. Lövhədə olub siyahıda olmayan masa sona əlavə olunur. */
        fun withFreeTables(tables: List<DiningTable>, busy: List<TableCard>): List<TableCard> {
            val byId = busy.associateBy { it.id }
            val known = tables.map { it.id }.toSet()
            return tables.map { t -> byId[t.id] ?: TableCard(t.id, t.name, t.zone, null, 0, null) } + busy.filter { it.id !in known }
        }
    }
}

/**
 * Bir masanın göndərilməmiş səbəti. `client_uuid` ilk göndərişdə yaranır və yalnız cavab alınandan sonra silinir:
 * şəbəkə kəsilib təkrar basılsa sifariş iki dəfə yaranmır. uuid yarananda səbətin sətirləri [snapshot]-da saxlanır:
 * ilk sorğu əslində serverə çatıbsa (`duplicate:true`), server yalnız onları qəbul edib, sonrakı dəyişikliklər səbətdə qalır.
 */
class WaiterCart {
    val lines = mutableStateListOf<CartLine>()
    var tableId: Long? by mutableStateOf(null)
        private set
    var notes: String by mutableStateOf("")
    var pendingUuid: String? = null
        private set
    private var snapshot: List<CartLine> = emptyList()

    val total: Long get() = lines.sumOf { it.total }
    val count: Int get() = lines.sumOf { it.quantity }

    /** Başqa masa açılırsa köhnə səbət silinir. */
    fun open(table: Long) {
        if (tableId != table) clear()
        tableId = table
    }

    /** Kassanın Kassa.add-ı: eyni seçim və qeyd bir sətirdə toplanır. Bitmiş məhsul əlavə olunmur. */
    fun add(
        item: MenuItem, variant: Option? = null, addons: List<Option> = emptyList(), half: Boolean = false,
        quantity: Int = 1, notes: String = "",
    ) {
        if (item.soldOut || quantity <= 0) return
        val useHalf = half && item.halfPrice != null
        val line = CartLine(item.id, item.name, quantity, item.unitPrice(variant, addons, useHalf), notes.trim().take(100), variant, addons, useHalf)
        val index = lines.indexOfFirst { it.sameAs(line) }
        if (index >= 0) lines[index] = lines[index].copy(quantity = minOf(lines[index].quantity + quantity, 999))
        else lines += line
    }

    /**
     * Kassanın Kassa.addLunch-ı: dəst bir ədəd əlavə olunur, eyni tərkib bir sətirdə toplanır.
     * `excluded` — müştərinin istəmədiyi yeməklər (qiymət dəyişmir); hamısı çıxarıla bilməz.
     */
    fun addLunch(lunch: Lunch, excluded: List<Long> = emptyList()) {
        val dropped = excluded.filter { id -> lunch.dishes.any { it.id == id } }.distinct()
        if (dropped.size >= lunch.dishes.size) return
        val line = CartLine(null, lunch.name, 1, lunch.price, "", lunch = lunch, excluded = dropped)
        val index = lines.indexOfFirst { it.sameAs(line) }
        if (index >= 0) lines[index] = lines[index].copy(quantity = minOf(lines[index].quantity + 1, 999))
        else lines += line
    }

    fun quantity(menuItemId: Long): Int = lines.filter { it.lunch == null && it.menuItemId == menuItemId }.sumOf { it.quantity }

    fun lunchQuantity(lunchId: Long): Int = lines.filter { it.lunch?.id == lunchId }.sumOf { it.quantity }

    fun setQuantity(line: CartLine, quantity: Int) {
        val index = lines.indexOf(line)
        if (index < 0) return
        if (quantity <= 0) lines.removeAt(index) else lines[index] = line.copy(quantity = minOf(quantity, 999))
    }

    fun setNotes(line: CartLine, text: String) {
        val index = lines.indexOf(line)
        if (index >= 0) lines[index] = line.copy(notes = text.take(100))
    }

    fun clear() {
        lines.clear()
        notes = ""
        pendingUuid = null
        snapshot = emptyList()
    }

    /**
     * Göndərir; xəta (Offline, ApiError) yuxarı çıxır və səbət, uuid saxlanır. `duplicate:true` gələndə səbətdən
     * yalnız uuid yarananda səbətdə olan sətirlər çıxılır, sonradan əlavə olunanlar qalır.
     */
    suspend fun send(orders: WaiterOrders, seating: Seating = Seating.NONE): SentOrder {
        val table = tableId ?: throw ApiError(0, "Masa seçilməyib.")
        if (lines.isEmpty()) throw ApiError(0, "Səbət boşdur")
        val uuid = pendingUuid ?: newClientUuid().also {
            pendingUuid = it
            snapshot = lines.toList()
        }
        val sent = lines.toList()
        val result = orders.send(table, sent, notes, uuid, seating)
        // Sorğu gedərkən əlavə olunan sətir itməsin: yalnız serverin qəbul etdikləri çıxılır
        subtract(if (result.duplicate) snapshot else sent)
        notes = ""
        pendingUuid = null
        snapshot = emptyList()
        return result
    }

    /** Qəbul olunmuş sətirləri səbətdən çıxır: eyni seçimli sətrin sayı azalır, sıfıra düşən silinir. */
    private fun subtract(accepted: List<CartLine>) {
        for (done in accepted) {
            val index = lines.indexOfFirst { it.sameAs(done) }
            if (index < 0) continue
            val left = lines[index].quantity - done.quantity
            if (left <= 0) lines.removeAt(index) else lines[index] = lines[index].copy(quantity = left)
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun newClientUuid(): String = Uuid.random().toString()
}
