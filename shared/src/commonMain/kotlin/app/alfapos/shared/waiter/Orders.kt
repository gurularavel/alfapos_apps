package app.alfapos.shared.waiter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Menyunun məhsulu (bootstrap `items`): qiymət qəpiklə. Variant, əlavə və yarım porsiya seçimi hələ yoxdur. */
data class MenuItem(val id: Long, val name: String, val price: Long, val categoryId: Long?, val soldOut: Boolean = false)

data class MenuCategory(val id: Long, val name: String)

/** Zalın masası (bootstrap `tables`): `zone` — mərtəbə / zal. */
data class DiningTable(val id: Long, val name: String, val zone: String?, val seats: Int)

/**
 * Daxil olandan sonra `native/bootstrap` cavabından ofisiantın menyusu (kassanın PosData-sı kimi).
 * Gizlədilmiş və çəki ilə satılan məhsullar göstərilmir: telefonda tərəzi yoxdur.
 */
class WaiterMenu(val items: List<MenuItem>, val categories: List<MenuCategory>, val tables: List<DiningTable>) {
    companion object {
        val EMPTY = WaiterMenu(emptyList(), emptyList(), emptyList())

        fun from(bootstrap: J) = WaiterMenu(
            items = bootstrap["items"].items.filter { it["enabled"].bool && !it["sold_by_weight"].bool }.map {
                val stock = it["stock"]
                MenuItem(
                    it["id"].long, it["title"].str.orEmpty(), it["price"].cents, it["category_id"].longOrNull,
                    soldOut = (!stock.isNull && stock.double <= 0.0) || it["out_ingredients"].items.isNotEmpty(),
                )
            },
            categories = bootstrap["categories"].items.map { MenuCategory(it["id"].long, it["title"].str.orEmpty()) },
            tables = bootstrap["tables"].items.map {
                DiningTable(it["id"].long, it["title"].str.orEmpty(), it["floor"].str, maxOf(1, it["seats"].long.toInt()))
            },
        )
    }
}

/** Masalar ekranının kartı: `orderId` — açıq hesabın ilk sifarişi (boş masada null), `total` — ödəniləcək məbləğ. */
data class TableCard(val id: Long, val name: String, val zone: String?, val orderId: Long?, val total: Long, val waiter: String?) {
    val busy: Boolean get() = orderId != null
}

/** Səbətin sətri: kassanın CartLine.payload()-u ilə eyni sahələr gedir. */
data class CartLine(val menuItemId: Long, val name: String, val quantity: Int, val price: Long, val notes: String) {
    val total: Long get() = price * quantity
}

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

/**
 * Ofisiantın sifariş sorğuları (kassanın Kassa.kt protokolu): masaların vəziyyəti `dashboard/orders/board`-dan,
 * mətbəxə göndərmə `dashboard/pos/orders` (action=kitchen). Serverdə ayrıca `dashboard/orders/{id}` yoxdur:
 * kassa da masanın hesabını lövhədəki qrupdan götürür, ona görə [order] lövhəni oxuyur.
 */
class WaiterOrders(private val api: ApiClient) {
    /** Açıq hesabı olan masalar. Masasız (özü aparır, çatdırılma) sifarişlər buraya düşmür. */
    suspend fun board(): List<TableCard> = api.get("dashboard/orders/board").items
        .filter { it["is_table"].bool && it["unpaid_ids"].items.isNotEmpty() }
        .map { group ->
            TableCard(
                id = group["key"].str.orEmpty().removePrefix("t").toLongOrNull() ?: 0,
                name = group["title"].str.orEmpty(),
                zone = group["floor"].str,
                orderId = group["unpaid_ids"][0].long,
                total = group["due"].cents,
                waiter = group["orders"].items.firstNotNullOfOrNull { it["waiter"].str },
            )
        }

    /** Sifarişin aid olduğu masanın (qrupun) bütün açıq hesabı. */
    suspend fun order(orderId: Long): OrderDetail {
        val group = api.get("dashboard/orders/board").items.firstOrNull { g -> g["orders"].items.any { it["id"].long == orderId } }
            ?: throw ApiError(404, "Sifariş tapılmadı. Hesab bağlanmış ola bilər.")
        val orders = group["orders"].items
        return OrderDetail(
            tableId = if (group["is_table"].bool) group["key"].str.orEmpty().removePrefix("t").toLongOrNull() else null,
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

    /**
     * Masaya yeni sifariş mətbəxə gedir; yaranan sifarişin id-si qaytarılır. `clientUuid` təkrar göndərişdə eyni qalır:
     * cavab itsə də server (PosController::store) ikinci sifariş yaratmır, əvvəlkini qaytarır.
     */
    suspend fun send(tableId: Long, lines: List<CartLine>, notes: String, clientUuid: String): Long {
        val response = api.post(
            "dashboard/pos/orders",
            mapOf(
                "action" to "kitchen",
                "cart" to lines.map { line ->
                    buildMap {
                        put("menu_item_id", line.menuItemId)
                        put("quantity", line.quantity)
                        put("is_half", false)
                        put("addon_ids", emptyList<Long>())
                        if (line.notes.isNotBlank()) put("notes", line.notes.trim())
                    }
                },
                "delivery_type" to "dinein",
                "customer_id" to null,
                "store_table_id" to tableId,
                "discount_type" to null,
                "discount_value" to 0,
                "no_service_charge" to false,
                "hourly" to false,
                "guest_count" to null,
                "notes" to notes.trim().ifBlank { null },
                "draft_id" to null,
                "payment_type_id" to null,
                "client_uuid" to clientUuid,
            ),
        )
        return response["order"]["id"].longOrNull ?: throw ApiError(0, "Serverin cavabı oxunmadı.")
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
 * Bir masanın göndərilməmiş səbəti. `client_uuid` ilk göndərişdə yaranır və yalnız uğurdan sonra silinir:
 * şəbəkə kəsilib təkrar basılsa sifariş iki dəfə yaranmır.
 */
class WaiterCart {
    val lines = mutableStateListOf<CartLine>()
    var tableId: Long? by mutableStateOf(null)
        private set
    var notes: String by mutableStateOf("")
    var pendingUuid: String? = null
        private set

    val total: Long get() = lines.sumOf { it.total }
    val count: Int get() = lines.sumOf { it.quantity }

    /** Başqa masa açılırsa köhnə səbət silinir. */
    fun open(table: Long) {
        if (tableId != table) clear()
        tableId = table
    }

    fun add(item: MenuItem) {
        if (item.soldOut) return
        val index = lines.indexOfFirst { it.menuItemId == item.id && it.notes.isBlank() }
        if (index >= 0) lines[index] = lines[index].copy(quantity = lines[index].quantity + 1)
        else lines += CartLine(item.id, item.name, 1, item.price, "")
    }

    fun quantity(menuItemId: Long): Int = lines.filter { it.menuItemId == menuItemId }.sumOf { it.quantity }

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
    }

    /** Göndərir; xəta (Offline, ApiError) yuxarı çıxır və səbət, uuid saxlanır. */
    suspend fun send(orders: WaiterOrders): Long {
        val table = tableId ?: throw ApiError(0, "Masa seçilməyib.")
        if (lines.isEmpty()) throw ApiError(0, "Səbət boşdur")
        val uuid = pendingUuid ?: newClientUuid().also { pendingUuid = it }
        val sent = lines.toList()
        val id = orders.send(table, sent, notes, uuid)
        // Sorğu gedərkən əlavə olunan sətir itməsin: yalnız göndərilənlər silinir
        sent.forEach { lines.remove(it) }
        notes = ""
        pendingUuid = null
        return id
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun newClientUuid(): String = Uuid.random().toString()
}
