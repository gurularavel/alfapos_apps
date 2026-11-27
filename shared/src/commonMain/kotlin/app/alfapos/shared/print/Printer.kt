package app.alfapos.shared.print

import app.alfapos.shared.net.J
import app.alfapos.shared.net.Money
import app.alfapos.shared.store.KeyValueStore

/** Çap alınmadı: mesaj ekrana olduğu kimi çıxır ("Printerə çatmaq olmadı (192.168.1.50:9100): ..."). */
class PrintFailed(message: String) : Exception(message)

/** Sənədi şəbəkə printerinə göndərən (testdə saxtası qoyulur). Alınmasa [PrintFailed] atır. */
interface DocPrinter {
    suspend fun print(address: String, doc: PrintDoc)
}

/**
 * Şəbəkə termal printeri (ESC/POS, port 9100), kassanın print/Printer.kt-si: çek şəkil kimi (GS v 0) gedir, sonda kəsilir.
 * Android-də android.graphics ilə çəkilir; iOS hissəsi sonrakı mərhələdədir.
 */
expect class ReceiptPrinter() : DocPrinter {
    override suspend fun print(address: String, doc: PrintDoc)
}

/**
 * Bu telefonun printerləri (kassanın Prefs.receiptPrinter / kitchenPrinter-i): `printer.receipt`, defolt mətbəx `printer.kitchen`,
 * şöbənin öz printeri `printer.kitchen.<şöbə id>`. Şöbənin printeri boşdursa mətbəx printeri, o da boşdursa qəbz printeri.
 */
class PrinterAddresses(private val store: KeyValueStore) {
    var receipt: String
        get() = store.get(RECEIPT).orEmpty()
        set(value) = store.set(RECEIPT, value.trim().ifEmpty { null })

    /** Şöbənin çeki hara gedir (boş — heç bir printer təyin olunmayıb). */
    fun kitchen(departmentId: Long?): String = ownKitchen(departmentId).ifBlank { ownKitchen(null) }.ifBlank { receipt }

    /** Yalnız bu şöbəyə (null — defolt mətbəx printerinə) yazılmış ünvan. */
    fun ownKitchen(departmentId: Long?): String = store.get(key(departmentId)).orEmpty()

    fun setKitchen(departmentId: Long?, address: String) = store.set(key(departmentId), address.trim().ifEmpty { null })

    /** Telefonda heç olmasa bir printer yazılıb (yoxdursa avtomatik çap səssizcə keçilir: çapı kassa və ya çap stansiyası edir). */
    fun anyConfigured(departments: List<Department>): Boolean =
        receipt.isNotBlank() || ownKitchen(null).isNotBlank() || departments.any { ownKitchen(it.id).isNotBlank() }

    private fun key(departmentId: Long?) = if (departmentId == null) KITCHEN else "$KITCHEN.$departmentId"

    companion object {
        const val RECEIPT = "printer.receipt"
        const val KITCHEN = "printer.kitchen"

        /** "192.168.1.50" / "192.168.1.50:9100" → host, port. */
        fun parse(address: String): Pair<String, Int>? {
            val value = address.trim()
            if (value.isEmpty()) return null
            val host = value.substringBefore(':').trim()
            val port = value.substringAfter(':', "9100").trim().toIntOrNull() ?: 9100
            return if (host.isEmpty()) null else host to port
        }
    }
}

/** Kassada çap olunan şöbə (bootstrap `departments`, `print_at = pos`): öz printeri ola bilər. */
data class Department(val id: Long, val name: String)

/** Bootstrap-dakı çap ayarları (kassanın PosData-sı): kağız eni, başlıq, mağaza, avtomatik mətbəx çeki. */
data class PrintSettings(
    val shopName: String = "AlfaPOS",
    val address: String? = null,
    val phone: String? = null,
    val paperWidth: Int = 80,
    val header: String? = null,
    val showStoreDetails: Boolean = false,
    val kitchenMinHeight: Int = 100,
    val autoPrintKot: Boolean = false,
    val departments: List<Department> = emptyList(),
) {
    /** Sətirdə simvol: 58 mm — 32, 80 mm — 48. */
    val width: Int get() = if (paperWidth == 58) 32 else 48

    companion object {
        fun from(bootstrap: J): PrintSettings {
            val print = bootstrap["print"]
            return PrintSettings(
                shopName = bootstrap["shop"]["name"].str ?: "AlfaPOS",
                address = bootstrap["shop"]["address"].str,
                phone = bootstrap["shop"]["phone"].str,
                paperWidth = print["paper_width"].long.toInt().takeIf { it > 0 } ?: 80,
                header = print["header"].str,
                showStoreDetails = print["show_store_details"].bool,
                kitchenMinHeight = if (print.has("kitchen_min_height")) print["kitchen_min_height"].long.toInt() else 100,
                autoPrintKot = bootstrap["autoPrintKot"].bool,
                departments = bootstrap["departments"].items.filter { (it["print_at"].str ?: "pos") == "pos" }
                    .map { Department(it["id"].long, it["name"].str.orEmpty()) },
            )
        }
    }
}

/** Mətbəx çekinin məhsulu (native/orders/{id}/kitchen → slips[].groups[].items[]). */
data class KitchenItem(val qty: Long, val title: String, val variant: String?, val addons: String?, val notes: String?, val total: Long)

data class KitchenGroup(val name: String, val items: List<KitchenItem>)

/** Bir şöbənin çeki: `departmentId` null — bütün şöbələr bir çekdə (defolt mətbəx printerinə). */
data class KitchenSlip(val departmentId: Long?, val title: String, val groups: List<KitchenGroup>)

/** Serverin mətbəx çeki cavabı (native/orders/{id}/kitchen). */
data class KitchenTicket(
    val shop: String?, val token: Long, val place: String?, val time: String?, val isAddition: Boolean, val previous: String?,
    val transferred: String?, val notes: String?, val showPrices: Boolean, val slips: List<KitchenSlip>,
) {
    companion object {
        private fun text(value: J): String? = value.str?.takeIf { it.isNotBlank() }

        fun from(json: J) = KitchenTicket(
            shop = text(json["shop"]), token = json["token"].long, place = text(json["place"]), time = text(json["time"]),
            isAddition = json["is_addition"].bool, previous = text(json["previous"]), transferred = text(json["transferred"]),
            notes = text(json["notes"]), showPrices = json["show_prices"].bool,
            slips = json["slips"].items.map { slip ->
                KitchenSlip(
                    slip["department_id"].longOrNull, slip["title"].str.orEmpty(),
                    slip["groups"].items.map { group ->
                        KitchenGroup(
                            group["name"].str.orEmpty(),
                            group["items"].items.map {
                                KitchenItem(it["qty"].long, it["title"].str.orEmpty(), text(it["variant"]), text(it["addons"]), text(it["notes"]), it["total"].cents)
                            },
                        )
                    },
                )
            },
        )
    }
}

/** Masa / məhsul köçürmə çeki (native/transfer-slip). */
data class TransferInfo(val from: String, val to: String, val toTitle: String, val at: String?, val by: String?, val orders: List<Order>) {
    data class Order(val token: Long, val time: String, val items: List<Item>)
    data class Item(val qty: Long, val title: String, val variant: String?)

    companion object {
        fun from(json: J) = TransferInfo(
            from = json["from"].str.orEmpty(), to = json["to"].str.orEmpty(), toTitle = json["to_title"].str ?: json["to"].str.orEmpty(),
            at = json["at"].str, by = json["by"].str?.takeIf { it.isNotBlank() },
            orders = json["orders"].items.map { order ->
                Order(
                    order["token_no"].long, order["time"].str.orEmpty(),
                    order["items"].items.map { Item(it["qty"].long, it["title"].str.orEmpty(), it["variant"].str?.takeIf { v -> v.isNotBlank() }) },
                )
            },
        )
    }
}

/** Hesab çekinin sətri (lövhədəki ödənilməmiş, ləğv olunmamış məhsul). Qiymətlər qəpiklə. */
data class BillLine(val title: String, val variant: String?, val gift: Boolean, val qty: Long, val price: Long, val total: Long)

/** Masanın ödənilməmiş hesabı (kassanın BoardGroup-u): abunə, çatdırılma, depozit fərqi, ödəniləcək cəm. */
data class Bill(
    val title: String, val lines: List<BillLine>, val hourly: Long, val deliveryFee: Long, val depositTopup: Long, val due: Long,
    val deliveryAddress: String? = null, val deliveryPhone: String? = null,
)

/** Çap olunan sənəd: məzmunu kassanın print/Documents.kt-si ilə eynidir (sayt və Windows kassası ilə eyni görünüş). */
sealed class PrintDoc {
    abstract val settings: PrintSettings

    abstract fun receipt(): Receipt

    protected fun m(cents: Long) = Money.format(cents)

    protected fun header(): Receipt {
        val r = Receipt(settings.width).center().bold(true).big(true).wrap(settings.header ?: settings.shopName).big(false).bold(false)
        if (settings.showStoreDetails) {
            if (!settings.address.isNullOrBlank()) r.wrap(settings.address)
            if (!settings.phone.isNullOrBlank()) r.line(settings.phone)
        }
        return r.left()
    }

    /** Mətbəx çeki serverdən: bir şöbənin (və ya bütün şöbələrin) məhsulları (Documents.kitchenTicket). */
    data class Kitchen(override val settings: PrintSettings, val ticket: KitchenTicket, val slip: KitchenSlip) : PrintDoc() {
        override fun receipt(): Receipt {
            val r = Receipt(settings.width).minHeight(settings.kitchenMinHeight)
            r.center().bold(true).line(ticket.shop ?: settings.shopName).line(slip.title).bold(false)
            ticket.transferred?.let { r.bold(true).wrap("Köçürülüb: $it").bold(false) }
            if (ticket.isAddition) {
                r.big(true).bold(true).line("ƏLAVƏ SİFARİŞ").big(false).bold(false)
                ticket.previous?.let { r.line("Əvvəlki: $it") }
            }
            r.big(true).bold(true).line("#${ticket.token}").big(false).bold(false)
            r.wrap(ticket.place).line(ticket.time).left().rule()
            slip.groups.forEach { group ->
                if (slip.groups.size > 1) r.bold(true).line(group.name.uppercase()).bold(false)
                group.items.forEach { item ->
                    val name = "${item.qty} x ${item.title}" + (item.variant?.let { " ($it)" } ?: "")
                    r.bold(true)
                    if (ticket.showPrices) r.pair(name, m(item.total)) else r.wrap(name)
                    r.bold(false)
                    item.addons?.let { r.wrap("   + $it") }
                    item.notes?.let { r.bold(true).wrap("   * $it").bold(false) }
                }
            }
            ticket.notes?.let { r.rule().bold(true).wrap("Qeyd: $it").bold(false) }
            return r
        }
    }

    /** Hesab çeki (ödənişdən əvvəl): masanın ödənilməmiş sifarişləri (Documents.check). Loqo çəkilmir. */
    data class Check(override val settings: PrintSettings, val bill: Bill, val at: String) : PrintDoc() {
        override fun receipt(): Receipt {
            val r = header()
            r.center().bold(true).line("HESAB").bold(false).left()
            r.line("${bill.title}  $at")
            bill.deliveryAddress?.let { address ->
                r.bold(true).wrap("Çatdırılma: $address").bold(false)
                bill.deliveryPhone?.let { r.line("Telefon: $it") }
            }
            r.rule().itemHeader()
            bill.lines.forEach { line ->
                r.item(line.title + (line.variant?.let { " ($it)" } ?: "") + if (line.gift) " — Hədiyyə" else "", line.qty.toString(), m(line.price), m(line.total))
            }
            r.rule()
            if (bill.hourly > 0) r.pair("Abunə haqqı", m(bill.hourly))
            if (bill.deliveryFee > 0) r.pair("Çatdırılma haqqı", m(bill.deliveryFee))
            if (bill.depositTopup > 0) r.pair("Depozitə qədər fərq", m(bill.depositTopup))
            r.bold(true).big(true).pair("CƏMİ", m(bill.due)).big(false).bold(false)
            return r.line("").center().line("Ödəniş edilməyib").left()
        }
    }

    /** Mətbəxə köçürmə çeki ("Masa 3 -> Masa 7"), Documents.transferSlip. */
    data class Transfer(override val settings: PrintSettings, val slip: TransferInfo) : PrintDoc() {
        override fun receipt(): Receipt {
            val r = Receipt(settings.width)
            r.center().bold(true).line(settings.shopName).bold(false).line("MƏTBƏX ÇEKİ")
            r.big(true).bold(true).line("MASA KÖÇÜRÜLDÜ").wrap("${slip.from} -> ${slip.to}").big(false).bold(false)
            r.line((slip.at ?: "") + (slip.by?.let { " · $it" } ?: "")).left().rule()
            slip.orders.forEach { order ->
                r.bold(true).line("Token #${order.token} (${order.time})").bold(false)
                order.items.forEach { item -> r.wrap("${item.qty}x ${item.title}" + (item.variant?.let { " ($it)" } ?: "")) }
                r.rule()
            }
            return r.center().bold(true).wrap("Yeməkləri ${slip.toTitle} masasına verin").bold(false).left()
        }
    }

    /** Printer ayarlarındakı "Sınaq" (Documents.test). */
    data class Test(override val settings: PrintSettings, val device: String, val at: String) : PrintDoc() {
        override fun receipt(): Receipt = Receipt(settings.width)
            .center().bold(true).big(true).line("AlfaPOS").big(false).line("Sınaq çapı").bold(false).line(device).line(at).left().rule()
            .pair("Azərbaycan hərfləri:", "ə ğ ı ö ş ü ç").pair("Ə Ğ I Ö Ş Ü Ç", "12.50 AZN").rule().center().line("Printer işləyir").left()
    }
}
