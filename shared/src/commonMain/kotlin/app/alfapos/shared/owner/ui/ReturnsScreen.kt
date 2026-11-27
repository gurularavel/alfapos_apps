package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import app.alfapos.shared.owner.ReturnRow
import app.alfapos.shared.owner.ReturnsList
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import kotlinx.coroutines.launch

/**
 * Ləğvlər bölməsi: seçilmiş dövrün ləğv və qaytarmaları. Server dövrün hamısını bir dəfəyə verir (səhifələmir),
 * telefon isə siyahını [PAGE]-lik hissələrlə "Daha çox" ilə açır.
 */
class ReturnsModel(private val owner: OwnerState) {
    var list: ReturnsList? by mutableStateOf(null)
        private set
    var shown: Int by mutableStateOf(PAGE)
        private set
    val period = PeriodModel()

    suspend fun load() {
        val result = owner.guarded { owner.data.returns(period.from, period.to) } ?: return
        list = result
        shown = PAGE
    }

    fun more() {
        shown += PAGE
    }

    fun reset() {
        list = null
        shown = PAGE
        period.reset()
    }

    companion object {
        const val PAGE = 25
    }
}

/** Ləğv və qaytarma (kassanın ReturnsPage-i, yalnız baxış): kim edib, kim təsdiqləyib, niyə. */
@Composable
fun ReturnsScreen(state: OwnerState) {
    val model = state.returns
    val period = model.period
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { period.refresh() }
    LaunchedEffect(period.from, period.to) {
        val loaded = model.list
        if (loaded == null || loaded.from != period.from || loaded.to != period.to) model.load()
    }
    Column(Modifier.fillMaxSize()) {
        PhoneHeader("Ləğv və qaytarma", period.label) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.load() } }
        }
        PeriodPicker(period)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Palette.Brand500) else Spacer(Modifier.height(2.dp))
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        val list = model.list
        if (list == null) {
            Pending(state.busy)
            return@Column
        }
        val stats = list.stats
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stat("${stats.voids} · " + money(stats.voidCents), "Ləğv (ödənişdən əvvəl)", Modifier.weight(1f), Palette.Amber700)
                        Stat("${stats.refunds} · " + money(stats.refundCents), "Qaytarma (pul geri)", Modifier.weight(1f), Palette.Red600)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stat(money(stats.wasteCents), "İsraf itkisi (maya)", Modifier.weight(1f))
                        val warn = stats.afterBill > 0
                        Stat(
                            stats.afterBill.toString(), "Hesab çekindən sonra ləğv",
                            Modifier.weight(1f).then(if (warn) Modifier.border(2.dp, Palette.Red600, RoundedCornerShape(14.dp)) else Modifier),
                            if (warn) Palette.Red600 else Palette.Ink,
                        )
                    }
                    if (stats.afterBill > 0) {
                        Text(
                            "⚠ Müştəriyə hesab verilib, sonra məhsul silinib — yoxlayın.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Red600,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Red50).padding(10.dp),
                        )
                    }
                }
            }
            items(list.rows.take(model.shown), key = { it.id }) { ReturnItem(it) }
            if (list.rows.isEmpty()) item { Empty("Bu dövrdə ləğv və qaytarma yoxdur") }
            if (list.rows.size > model.shown) {
                item {
                    SecondaryButton("Daha çox göstər (${list.rows.size - model.shown})", Modifier.fillMaxWidth().testTag("returns_more")) { model.more() }
                }
            }
        }
    }
}

@Composable
private fun ReturnItem(r: ReturnRow) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.item, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(money(r.amountCents), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Ink)
                if (r.costCents > 0) Text("maya " + money(r.costCents), fontSize = 12.sp, color = Palette.Zinc500)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            if (r.refund) Badge("Qaytarma", Palette.Red600, Palette.Red50) else Badge("Ləğv", Palette.Amber700, Palette.Amber50)
            if (r.afterBill) Badge("çekdən sonra", Color.White, Palette.Red600)
            Text(r.stock, fontSize = 12.sp, color = Palette.Zinc500)
        }
        Text(r.reason, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Zinc700)
        r.note?.let { Text(it, fontSize = 13.sp, color = Palette.Zinc500) }
        Text(
            stamp(r.createdAt) + " · " + r.order, fontSize = 12.sp, color = Palette.Zinc500, modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            listOfNotNull(
                r.orderCreator?.let { "Sifarişi verən: $it" },
                r.requester?.let { "Edən: $it" },
                "Təsdiq: " + (r.approver ?: "—"),
            ).joinToString(" · "),
            fontSize = 12.sp, color = Palette.Zinc500,
        )
    }
}
