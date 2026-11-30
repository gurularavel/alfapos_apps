package app.alfapos.shared.owner

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.J
import app.alfapos.shared.store.KeyValueStore
import kotlin.math.roundToLong
import kotlin.random.Random

/** Bazarlıq siyahısındakı mal (`purchase-form` → items). Qiymət yazılmayıbsa null. */
data class PurchaseItem(val id: Long, val name: String, val unit: String, val unitLabel: String, val price: Double?)

/** Pulun çıxdığı balans (kassa, bank...). */
data class PurchaseAccount(val id: Long, val name: String, val balance: Double)

data class PurchaseSupplier(val id: Long, val name: String)

/** Son bazarlıqlar siyahısının sətri: `paid` — balansın adı və ya "Nisyə · tədarükçü". */
data class RecentPurchase(val id: Long, val date: String, val total: Double, val paid: String, val lines: String)

/**
 * `GET native/owner/purchase-form`. [units] — vahid kodu → ad ("kg" → "kq"). [toKassa] — restoranda Windows kassa
 * var: bazarlıq ona göndərilir və orada yazılır.
 */
data class PurchaseForm(
    val items: List<PurchaseItem>,
    val accounts: List<PurchaseAccount>,
    val suppliers: List<PurchaseSupplier>,
    val units: Map<String, String>,
    val toKassa: Boolean,
    val recent: List<RecentPurchase>,
)

/** Səbətin sətri: [itemId] yoxdursa yeni mal (adı ilə). */
data class DraftLine(val itemId: Long?, val name: String, val unit: String, val quantity: Double, val price: Double) {
    val total: Double get() = round2(quantity * price)
}

/** Göndərilmiş bazarlığın ödəniş seçimi: təkrar göndəriş eyni seçimlə gedir (başqa balansla eyni açar serverdə 409 verir). */
data class PendingSend(val accountId: Long?, val supplierId: Long?, val notes: String)

/**
 * Yazılmamış bazarlıq: [key] eyni bazarlığın təkrar göndərişini serverdə tanıdır (yazılandan sonra yenilənir).
 * [sent] doludursa göndəriş başlayıb, nəticəsi bilinmir ([pending]): səbət dəyişmir, yalnız eyni açarla təkrar göndərilir.
 */
data class PurchaseDraft(val key: String, val lines: List<DraftLine>, val sent: PendingSend? = null) {
    val total: Double get() = round2(lines.sumOf { it.total })
    val pending: Boolean get() = sent != null
}

sealed interface PurchaseResult {
    data class Saved(val id: Long, val total: Double) : PurchaseResult
    data object Queued : PurchaseResult
}

internal fun round2(value: Double): Double = (value * 100).roundToLong() / 100.0

/** "2,5" / "2.5" → 2.5 (Azərbaycan klaviaturasında ondalık vergüldür); yanlışdırsa null. */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** 3.0 → "3", 2.5 → "2.5" (sahələrdə göstərmək üçün). */
fun plainNumber(value: Double): String = if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()


/** Sahibin telefondan bazarlığı: forma və yazma (`OwnerPurchaseController`). */
class PurchaseApi(private val api: ApiClient) {

    suspend fun form(): PurchaseForm {
        val json = api.get("native/owner/purchase-form")
        return PurchaseForm(
            items = json["items"].items.map {
                PurchaseItem(
                    id = it["id"].long,
                    name = it["name"].str.orEmpty(),
                    unit = it["unit"].str.orEmpty(),
                    unitLabel = it["unit_label"].str ?: it["unit"].str.orEmpty(),
                    price = if (it["price"].isNull) null else it["price"].double,
                )
            },
            accounts = json["accounts"].items.map { PurchaseAccount(it["id"].long, it["name"].str.orEmpty(), it["balance"].double) },
            suppliers = json["suppliers"].items.map { PurchaseSupplier(it["id"].long, it["name"].str.orEmpty()) },
            units = json["units"].keys.associateWith { json["units"][it].str.orEmpty() },
            toKassa = json["to_kassa"].bool,
            recent = json["recent"].items.map {
                RecentPurchase(it["id"].long, it["date"].str.orEmpty(), it["total"].double, it["paid"].str.orEmpty(), it["lines"].str.orEmpty())
            },
        )
    }

    /** [accountId] verilibsə ondan ödənilir, yoxdursa nisyədir ([supplierId] mütləqdir). */
    suspend fun submit(draft: PurchaseDraft, accountId: Long?, supplierId: Long?, notes: String): PurchaseResult {
        val body = mutableMapOf<String, Any?>(
            "key" to draft.key,
            "lines" to draft.lines.map { line ->
                buildMap<String, Any?> {
                    if (line.itemId != null) put("purchase_item_id", line.itemId)
                    put("name", line.name)
                    put("unit", line.unit)
                    put("quantity", line.quantity)
                    put("price", line.price)
                }
            },
            "to_stock" to 1,
        )
        if (accountId != null) {
            body["account_id"] = accountId
        } else {
            body["on_credit"] = 1
            body["supplier_id"] = supplierId
        }
        if (notes.isNotBlank()) body["notes"] = notes.trim()
        val result = api.post("native/owner/purchases", body)
        return if (result["status"].str == "queued") PurchaseResult.Queued else PurchaseResult.Saved(result["id"].long, result["total"].double)
    }
}

/**
 * Səbət telefonda saxlanır (şifrələnmiş saxlayıcı): tətbiq bağlansa da itmir. [store] null-dursa yalnız yaddaşdadır.
 */
class DraftStore(private val store: KeyValueStore?) {

    /**
     * Saxlanmış səbət; yoxdursa (və ya oxunmursa) yeni açarla boş səbət. Səbət başqa sahibindirsə ([ownerId] fərqlidir)
     * atılır: eyni telefonda başqa adam daxil olanda köhnənin səbətini görmür.
     */
    fun load(ownerId: Long = 0): PurchaseDraft {
        val saved = store?.get(KEY) ?: return fresh()
        return try {
            val json = J.parse(saved)
            if (json["owner"].long != ownerId) return clear()
            val key = json["key"].str?.takeIf { it.length >= 8 } ?: return fresh()
            val pending = json["pending"]
            PurchaseDraft(
                key,
                json["lines"].items.map {
                    DraftLine(it["item_id"].longOrNull, it["name"].str.orEmpty(), it["unit"].str.orEmpty(), it["quantity"].double, it["price"].double)
                },
                if (pending.isNull) null else PendingSend(pending["account"].longOrNull, pending["supplier"].longOrNull, pending["notes"].str.orEmpty()),
            )
        } catch (e: Exception) {
            fresh()
        }
    }

    fun save(draft: PurchaseDraft, ownerId: Long = 0) {
        store?.set(
            KEY,
            J.stringify(
                mapOf(
                    "owner" to ownerId,
                    "key" to draft.key,
                    "pending" to draft.sent?.let { mapOf("account" to it.accountId, "supplier" to it.supplierId, "notes" to it.notes) },
                    "lines" to draft.lines.map {
                        mapOf("item_id" to it.itemId, "name" to it.name, "unit" to it.unit, "quantity" to it.quantity, "price" to it.price)
                    },
                ),
            ),
        )
    }

    /** Yazılandan sonra: yeni açarla boş səbət (köhnə açar təkrar göndərişi tanımaq üçün idi). */
    fun clear(): PurchaseDraft {
        store?.set(KEY, null)
        return fresh()
    }

    private fun fresh() = blank()

    companion object {
        const val KEY = "purchase_draft"

        /** Saxlanmayan boş səbət (giriş yoxdur / başqa sahibin səbəti atılıb). */
        fun blank() = PurchaseDraft(newKey(), emptyList())

        /** Təsadüfi 32 hex simvol (server 8–64 simvol istəyir). */
        fun newKey(): String = Random.nextBytes(16).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }
}
