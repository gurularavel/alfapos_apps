package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.owner.InvoiceDetail
import app.alfapos.shared.owner.InvoiceRow
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import kotlinx.coroutines.launch

/** Fakturalar bölməsi: serverin səhifələri "Daha çox" ilə yığılır; fakturaya toxunanda yalnız baxış. */
class InvoicesModel(private val owner: OwnerState) {
    var items: List<InvoiceRow> by mutableStateOf(emptyList())
        private set
    var loaded: Boolean by mutableStateOf(false)
        private set
    var page: Int by mutableStateOf(0)
        private set
    var lastPage: Int by mutableStateOf(1)
        private set
    var total: Long by mutableStateOf(0)
        private set
    var openId: Long? by mutableStateOf(null)
        private set
    var detail: InvoiceDetail? by mutableStateOf(null)
        private set

    /** Siyahının sürüşmə yeri: fakturadan qayıdanda yerində qalır. */
    val listState = LazyListState()

    val hasMore: Boolean get() = loaded && page < lastPage

    /** Birinci səhifə (yeniləmə də). */
    suspend fun load() {
        val first = owner.guarded { owner.data.invoices(1) } ?: return
        items = first.items
        page = first.page
        lastPage = first.lastPage
        total = first.total
        loaded = true
    }

    suspend fun more() {
        if (!hasMore) return
        val next = owner.guarded { owner.data.invoices(page + 1) } ?: return
        // Yeni çek gələndə səhifələr sürüşür: eyni faktura iki dəfə göstərilmir
        val known = items.mapTo(HashSet()) { it.id }
        items = items + next.items.filter { it.id !in known }
        page = next.page
        lastPage = next.lastPage
        total = next.total
    }

    fun select(id: Long) {
        openId = id
        detail = null
    }

    suspend fun loadDetail() {
        val id = openId ?: return
        val result = owner.guarded { owner.data.invoice(id) } ?: return
        if (openId == id) detail = result
    }

    /** Fakturadan siyahıya qayıdır; açıq faktura yoxdursa false. */
    fun closeDetail(): Boolean {
        if (openId == null) return false
        openId = null
        detail = null
        return true
    }

    fun reset() {
        items = emptyList()
        loaded = false
        page = 0
        lastPage = 1
        total = 0
        openId = null
        detail = null
    }
}

@Composable
fun InvoicesScreen(state: OwnerState) {
    if (state.invoices.openId != null) InvoiceScreen(state) else InvoiceList(state)
}

/** Fakturalar (kassanın InvoicesPage-i): ödənilmiş və ləğv edilmiş çeklər. Çap, qaytarma və ləğv yoxdur. */
@Composable
private fun InvoiceList(state: OwnerState) {
    val model = state.invoices
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (!model.loaded) model.load() }
    Column(Modifier.fillMaxSize()) {
        PhoneHeader("Fakturalar", if (model.loaded) "cəmi ${model.total}" else null) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.load() } }
        }
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        if (!model.loaded) {
            Pending(state.busy)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state = model.listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(model.items, key = { it.id }) { InvoiceItem(it) { model.select(it.id) } }
            if (model.items.isEmpty()) item { Empty("Faktura tapılmadı") }
            if (model.hasMore) {
                item {
                    SecondaryButton(
                        if (state.busy) "Yüklənir..." else "Daha çox", Modifier.fillMaxWidth().testTag("invoices_more"), enabled = !state.busy,
                    ) { scope.launch { model.more() } }
                }
            }
        }
    }
}

@Composable
private fun InvoiceItem(i: InvoiceRow, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(i.number, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            Spacer(Modifier.width(8.dp))
            StatusBadge(i.paid)
            Spacer(Modifier.weight(1f))
            Text(money(i.totalCents), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = if (i.paid) Palette.Ink else Palette.Zinc400)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOf(stamp(i.createdAt), i.tokens, i.customer, i.payment).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (i.refundedCents > 0) {
                Text("−" + money(i.refundedCents) + " qaytarılıb", fontSize = 12.sp, color = Palette.Red600, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StatusBadge(paid: Boolean) {
    if (paid) Badge("Ödənilib", Palette.Brand700, Palette.Brand50) else Badge("Ləğv", Palette.Red600, Palette.Red50)
}

/** Faktura (yalnız baxış): məlumat, məhsullar, cəmlər. */
@Composable
private fun InvoiceScreen(state: OwnerState) {
    val model = state.invoices
    val id = model.openId ?: return
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) { if (model.detail == null) model.loadDetail() }
    val d = model.detail
    Column(Modifier.fillMaxSize()) {
        PhoneHeader(d?.number ?: "Faktura", d?.let { stamp(it.createdAt) }, onBack = { model.closeDetail() }) {
            Box(Modifier.testTag("invoice_refresh")) {
                PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.loadDetail() } }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Palette.Brand500) else Spacer(Modifier.height(2.dp))
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        if (d == null) {
            Pending(state.busy)
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                    Text("Status", Modifier.weight(1f), fontSize = 14.sp, color = Palette.Zinc500)
                    StatusBadge(d.paid)
                }
                d.voidReason?.let { Info("Ləğv səbəbi", it) }
                Info("Token", d.tokens)
                d.table?.let { Info("Masa", it) }
                d.waiter?.let { Info("Sifarişi verən", it) }
                d.cashier?.let { Info("Kassir", it) }
                Info("Müştəri", d.customer)
                Info("Ödəniş", d.payment)
            }
            Card {
                Text("Məhsullar", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Ink, modifier = Modifier.padding(bottom = 6.dp))
                d.lines.forEach { line ->
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(line.text, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                        Spacer(Modifier.width(8.dp))
                        if (line.gift) Badge("Hədiyyə", Palette.Brand700, Palette.Brand50) else Text(money(line.cents), fontSize = 15.sp, color = Palette.Ink)
                    }
                }
                if (d.lines.isEmpty()) Text("Məhsul yoxdur.", color = Palette.Zinc500)
            }
            Card {
                Info("Ara cəm", money(d.subTotalCents))
                if (d.discountCents > 0) Info("Endirim", "−" + money(d.discountCents))
                if (d.serviceCents > 0) Info("Servis haqqı", money(d.serviceCents))
                if (d.taxCents > 0) Info("Vergi", money(d.taxCents))
                if (d.deliveryCents > 0) Info("Çatdırılma", money(d.deliveryCents))
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Cəm", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
                    Text(money(d.totalCents), fontSize = 18.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
                }
                if (d.refundedCents > 0) {
                    Text("−" + money(d.refundedCents) + " müştəriyə qaytarılıb", fontSize = 14.sp, color = Palette.Red600, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(14.dp), content = content)
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp, color = Palette.Zinc500)
        Spacer(Modifier.width(8.dp))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
    }
}
