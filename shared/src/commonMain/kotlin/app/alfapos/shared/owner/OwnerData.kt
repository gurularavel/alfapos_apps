package app.alfapos.shared.owner

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.J
import app.alfapos.shared.net.Num
import app.alfapos.shared.waiter.Dates
import io.ktor.http.encodeURLQueryComponent

/** Hesabatlar siyahısının bir kartı (ReportController::REPORTS: kateqoriya, başlıq, təsvir). */
data class ReportLink(val slug: String, val group: String, val title: String, val description: String)

data class Branch(val id: Long, val name: String)

/**
 * Hesabat cədvəli (kassanın ReportPage-i): sütun başlıqları, hər sətrin xanaları mətn kimi, cəm sətri (yoxdursa null).
 * [from] / [to] — soruşulan günlər ("yyyy-MM-dd"); [branches] birdən çoxdursa filial seçimi göstərilir.
 */
data class ReportTable(
    val slug: String,
    val title: String,
    val description: String,
    val from: String,
    val to: String,
    val columns: List<String>,
    val rows: List<List<String>>,
    val total: List<String>?,
    val branches: List<Branch>,
)

/** Anbar məhsulu (inventory/index). Miqdarlar oxunaqlı mətndir ("2.5"), vahid adı ilə ("kq"). */
data class StockRow(
    val id: Long,
    val title: String,
    val quantity: String,
    val min: String,
    val unit: String,
    val supplier: String?,
    val supplierPhone: String?,
    /** Alış qiyməti ilə dəyər (qəpik); alış qiyməti yazılmayıbsa null. */
    val valueCents: Long?,
    /** Bitib (miqdar ≤ 0). */
    val out: Boolean,
    /** Az qalıb və ya bitib (miqdar ≤ minimum). */
    val low: Boolean,
)

/** inventory/index `stats`: bütün anbar üzrə (axtarışdan asılı deyil). `low` — az qalıb (bitməyib), `out` — bitib. */
data class StockStats(val all: Int, val low: Int, val out: Int, val valueCents: Long, val unpriced: Int)

private class StockPage(val items: List<StockRow>, val lastPage: Int, val stats: StockStats)

/**
 * Telefonda göstərilən anbar: [items] — əvvəl bitən və az qalanlar ([urgent]), sonra ümumi siyahının yüklənmiş
 * səhifələri ([page] / [lastPage]).
 */
data class StockList(val stats: StockStats, val urgent: List<StockRow>, val items: List<StockRow>, val page: Int, val lastPage: Int) {
    val hasMore: Boolean get() = page < lastPage
}

data class ReturnStats(val voids: Int, val voidCents: Long, val refunds: Int, val refundCents: Long, val wasteCents: Long, val afterBill: Int)

/** Ləğv / qaytarma sətri (returns/index). */
data class ReturnRow(
    val id: Long,
    val createdAt: String?,
    val order: String,
    val item: String,
    val amountCents: Long,
    val costCents: Long,
    val refund: Boolean,
    val afterBill: Boolean,
    val reason: String,
    val note: String?,
    val stock: String,
    val orderCreator: String?,
    val requester: String?,
    val approver: String?,
)

data class ReturnsList(val from: String, val to: String, val stats: ReturnStats, val rows: List<ReturnRow>)

data class InvoiceRow(
    val id: Long,
    val number: String,
    val createdAt: String?,
    val tokens: String,
    val customer: String,
    val payment: String,
    val totalCents: Long,
    val refundedCents: Long,
    val paid: Boolean,
)

/** Serverin səhifələnmiş siyahısının bir səhifəsi (Laravel paginator). */
data class Paged<T>(val items: List<T>, val page: Int, val lastPage: Int, val total: Long) {
    val hasMore: Boolean get() = page < lastPage
}

data class InvoiceLine(val text: String, val cents: Long, val gift: Boolean)

data class InvoiceDetail(
    val id: Long,
    val number: String,
    val createdAt: String?,
    val paid: Boolean,
    val voidReason: String?,
    val tokens: String,
    val table: String?,
    val waiter: String?,
    val cashier: String?,
    val customer: String,
    val payment: String,
    val lines: List<InvoiceLine>,
    val subTotalCents: Long,
    val discountCents: Long,
    val taxCents: Long,
    val serviceCents: Long,
    val deliveryCents: Long,
    val totalCents: Long,
    val refundedCents: Long,
)

/** Hesabat dövrü: hazır aralıqlar və istənilən tarix. */
enum class Period(val title: String) {
    Today("Bu gün"),
    Yesterday("Dünən"),
    Week("Bu həftə"),
    Month("Bu ay"),
    LastMonth("Keçən ay"),
    Year("Bu il"),
    Custom("Tarix seç");

    /** Bu günə görə aralıq ("yyyy-MM-dd" cütü); Custom üçün bu gün. */
    fun range(today: String): Pair<String, String> = when (this) {
        Yesterday -> Dates.shift(today, -1).let { it to it }
        Week -> Dates.weekStart(today) to today
        Month -> Dates.monthStart(today) to today
        LastMonth -> Dates.shift(Dates.monthStart(today), -1).let { Dates.monthStart(it) to it }
        Year -> today.take(4) + "-01-01" to today
        Today, Custom -> today to today
    }
}

/**
 * Sahib tətbiqinin oxuduğu idarəetmə səhifələri (kassanın admin səhifələri ilə eyni endpoint-lər). Yalnız GET:
 * heç bir dəyişdirmə, çap və ya təsdiq sorğusu yoxdur.
 */
class OwnerData(private val api: ApiClient) {

    /** `GET dashboard/reports`: qruplar üzrə hesabatlar, serverin sırası ilə. */
    suspend fun reports(): List<ReportLink> {
        val groups = api.page("dashboard/reports")["groups"]
        return groups.keys.flatMap { group ->
            val reports = groups[group]
            reports.keys.map { slug ->
                val meta = reports[slug]
                ReportLink(slug, meta[0].str ?: group, meta[1].str ?: slug, meta[2].str.orEmpty())
            }
        }
    }

    /** `GET dashboard/reports/{slug}?from&to[&branch_id]`. */
    suspend fun report(slug: String, from: String, to: String, branchId: Long?): ReportTable {
        val d = api.page("dashboard/reports/${slug.encodeURLQueryComponent()}?from=$from&to=$to" + (branchId?.let { "&branch_id=$it" } ?: ""))
        val columns = d["columns"].items.map { it.str.orEmpty() }
        val rows = d["rows"].items.map { row -> row.items.map { it.str.orEmpty() } }
        return ReportTable(
            slug = slug,
            title = d["meta"][1].str ?: slug,
            description = d["meta"][2].str.orEmpty(),
            from = from,
            to = to,
            columns = columns,
            rows = rows,
            total = if (d["summary"].isNull) null else d["summary"].items.map { it.str.orEmpty() },
            branches = d["branches"].items.map { Branch(it["id"].long, it["name"].str.orEmpty()) },
        )
    }

    /**
     * Anbar: əvvəl bitənlər (`?status=out`) və az qalanlar (`?status=low`) — bütün səhifələri, sonra ümumi siyahının
     * 1-ci səhifəsi (təkrarlar çıxılır). Statistika serverin `stats`-ıdır (kassadakı kartlar). [query] — serverin `q` axtarışı.
     */
    suspend fun stock(query: String = ""): StockList {
        val urgent = stockAll("out", query) + stockAll("low", query)
        val first = stockPage(1, null, query)
        return StockList(first.stats, urgent, merged(urgent, first.items), 1, first.lastPage)
    }

    /** Ümumi siyahının növbəti səhifəsi (az qalanlar artıq yuxarıdadır, təkrar düşmür). */
    suspend fun stockMore(list: StockList, query: String = ""): StockList {
        if (!list.hasMore) return list
        val next = stockPage(list.page + 1, null, query)
        return list.copy(items = merged(list.items, next.items), page = list.page + 1, lastPage = next.lastPage)
    }

    private fun merged(head: List<StockRow>, tail: List<StockRow>): List<StockRow> {
        val known = head.mapTo(HashSet()) { it.id }
        return head + tail.filter { it.id !in known }
    }

    private suspend fun stockAll(status: String, query: String): List<StockRow> {
        val rows = mutableListOf<StockRow>()
        var page = 1
        while (true) {
            val result = stockPage(page, status, query)
            rows += result.items
            if (page >= result.lastPage || page >= MAX_PAGES) break
            page++
        }
        return rows
    }

    private suspend fun stockPage(page: Int, status: String?, query: String): StockPage {
        val q = query.trim()
        val d = api.page(
            "dashboard/inventory?page=$page" + (status?.let { "&status=$it" } ?: "") + (if (q.isEmpty()) "" else "&q=" + q.encodeURLQueryComponent()),
        )
        val units = d["units"]
        val paginator = d["items"]
        val s = d["stats"]
        return StockPage(
            items = paginator["data"].items.map { stockRow(it, units) },
            lastPage = paginator["last_page"].long.toInt().coerceAtLeast(1),
            stats = StockStats(
                all = s["all"].long.toInt(), low = s["low"].long.toInt(), out = s["out"].long.toInt(),
                valueCents = s["value"].cents, unpriced = s["unpriced"].long.toInt(),
            ),
        )
    }

    private fun stockRow(i: J, units: J): StockRow {
        val unitKey = i["unit"].str.orEmpty()
        // Miqdar 4 onluq rəqəmlə gəlir: müqayisə 10⁻⁴ dəqiqliklə tam ədədlərlə
        val quantity = Num.scaled(i["quantity"].str, 4)
        val min = Num.scaled(i["min_quantity"].str, 4)
        val value = if (i["cost_price"].isNull) null else maxOf(0.0, i["quantity"].double) * i["cost_price"].double
        return StockRow(
            id = i["id"].long,
            title = i["title"].str.orEmpty(),
            quantity = qty(i["quantity"]),
            min = qty(i["min_quantity"]),
            unit = units[unitKey].str ?: unitKey,
            supplier = i["supplier"]["name"].str,
            supplierPhone = i["supplier"]["phone"].str,
            valueCents = value?.let { Num.scaled(it.toString(), 2) },
            out = quantity <= 0,
            low = quantity <= min,
        )
    }

    /** `GET dashboard/returns?from&to` — dövrün bütün ləğv və qaytarmaları (server səhifələmir). */
    suspend fun returns(from: String, to: String): ReturnsList {
        val d = api.page("dashboard/returns?from=$from&to=$to")
        val s = d["stats"]
        return ReturnsList(
            from = from,
            to = to,
            stats = ReturnStats(
                voids = s["voids"].long.toInt(), voidCents = s["void_amount"].cents,
                refunds = s["refunds"].long.toInt(), refundCents = s["refund_amount"].cents,
                wasteCents = s["waste_cost"].cents, afterBill = s["after_bill"].long.toInt(),
            ),
            rows = d["returns"].items.map { r ->
                val order = r["order"]
                ReturnRow(
                    id = r["id"].long,
                    createdAt = r["created_at"].str,
                    order = "#" + order["token_no"].str.orEmpty() + if (order["table"].isNull) "" else " · " + order["table"]["title"].str,
                    item = "${r["quantity"].long} × ${r["title"].str.orEmpty()}",
                    amountCents = r["amount"].cents,
                    costCents = r["cost"].cents,
                    refund = r["kind"].str == "refund",
                    afterBill = r["after_bill"].bool,
                    reason = REASONS[r["reason"].str.orEmpty()] ?: r["reason"].str.orEmpty(),
                    note = r["note"].str?.takeIf { it.isNotBlank() },
                    stock = if (r["stock_action"].str == "restore") "Stoka qayıtdı" else "İsraf",
                    orderCreator = r["order_creator"]["name"].str,
                    requester = r["requester"]["name"].str,
                    approver = r["approver"]["name"].str,
                )
            },
        )
    }

    /** `GET dashboard/invoices?page=N` — 25-lik səhifə, ən yenisi əvvəldə. */
    suspend fun invoices(page: Int): Paged<InvoiceRow> {
        val paginator = api.page("dashboard/invoices?page=$page")["invoices"]
        return Paged(
            items = paginator["data"].items.map { i ->
                InvoiceRow(
                    id = i["id"].long,
                    number = i["number"].str.orEmpty(),
                    createdAt = i["created_at"].str,
                    tokens = tokens(i),
                    customer = customer(i),
                    payment = i["payment_type"]["title"].str.orEmpty(),
                    totalCents = i["total"].cents,
                    refundedCents = i["refunded_total"].cents,
                    paid = i["status"].str == "paid",
                )
            },
            page = paginator["current_page"].long.toInt().coerceAtLeast(1),
            lastPage = paginator["last_page"].long.toInt().coerceAtLeast(1),
            total = paginator["total"].long,
        )
    }

    /**
     * Faktura: `GET dashboard/invoices/{id}/receipt?noprint=1` (qəbzin məlumatı). `native/invoices/{id}` işlədilmir:
     * o, çap sayını artırır və kassanın növbəti çapı "NÜSXƏ" çıxardı.
     */
    suspend fun invoice(id: Long): InvoiceDetail {
        val i = api.page("dashboard/invoices/$id/receipt?noprint=1")["invoice"]
        val orders = i["orders"].items
        val first = orders.firstOrNull() ?: J.EMPTY
        return InvoiceDetail(
            id = i["id"].long,
            number = i["number"].str.orEmpty(),
            createdAt = i["created_at"].str,
            paid = i["status"].str == "paid",
            voidReason = i["void_reason"].str?.takeIf { it.isNotBlank() },
            tokens = tokens(i),
            table = first["table"]["title"].str,
            waiter = first["creator"]["name"].str,
            cashier = i["creator"]["name"].str,
            customer = customer(i),
            payment = i["payment_type"]["title"].str.orEmpty(),
            lines = orders.flatMap { it["items"].items }.filter { it["status"].str != "cancelled" }.map { item ->
                val variant = item["variant_title"].str?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                InvoiceLine(
                    "${item["quantity"].long} × ${item["title"].str.orEmpty()}$variant",
                    item["price"].cents * item["quantity"].long,
                    !item["gift_price"].isNull,
                )
            },
            subTotalCents = i["sub_total"].cents,
            discountCents = i["discount_total"].cents,
            taxCents = i["tax_total"].cents,
            serviceCents = i["service_charge_total"].cents,
            deliveryCents = i["delivery_fee"].cents,
            totalCents = i["total"].cents,
            refundedCents = i["refunded_total"].cents,
        )
    }

    private fun tokens(invoice: J): String = invoice["orders"].items.joinToString(", ") { "#" + it["token_no"].long }

    private fun customer(invoice: J): String = if (invoice["customer"].isNull) "Gəlmə müştəri" else invoice["customer"]["name"].str.orEmpty()

    companion object {
        /** Bitən / az qalan siyahısında ən çox səhifə (30-luq). */
        private const val MAX_PAGES = 40

        /** ItemReturn::REASONS */
        val REASONS = mapOf(
            "not_liked" to "Müştəri bəyənmədi", "quality" to "Keyfiyyət (soyuq, bişməyib, dad)", "foreign" to "Yad cisim",
            "wrong" to "Səhv sifariş vurulub", "late" to "Çox gecikdi", "customer_left" to "Müştəri getdi", "other" to "Digər",
        )

        /** Miqdar: "400.0000" → "400", "2.5000" → "2.5". */
        fun qty(value: J): String {
            val text = value.str?.trim() ?: return "—"
            return if (text.contains('.')) text.trimEnd('0').trimEnd('.').ifEmpty { "0" } else text
        }
    }
}
