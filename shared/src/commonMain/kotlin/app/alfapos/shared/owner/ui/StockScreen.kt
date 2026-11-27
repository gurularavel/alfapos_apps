package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import app.alfapos.shared.owner.StockList
import app.alfapos.shared.owner.StockRow
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Anbar bölməsi: əvvəl bitən və az qalanlar, sonra ümumi siyahı səhifə-səhifə ("Daha çox").
 * Axtarış serverə gedir (`q`), yazmağı dayandıranda; kartlar serverin `stats`-ıdır.
 */
class StockModel(private val owner: OwnerState) {
    var list: StockList? by mutableStateOf(null)
        private set

    /** Axtarış sahəsindəki mətn. */
    var search: String by mutableStateOf("")

    /** Son yüklənən siyahının axtarışı. */
    var query: String by mutableStateOf("")
        private set

    /** Göstərilən məhsullar (az qalanlar yuxarıda); yüklənməyibsə null. */
    val rows: List<StockRow>? get() = list?.items

    val listState = LazyListState()

    suspend fun load() {
        val q = search.trim()
        val result = owner.guarded { owner.data.stock(q) } ?: return
        list = result
        query = q
    }

    suspend fun more() {
        val current = list ?: return
        val next = owner.guarded { owner.data.stockMore(current, query) } ?: return
        if (list === current) list = next
    }

    fun reset() {
        list = null
        search = ""
        query = ""
    }
}

/** Anbar (kassanın InventoryPage-i, yalnız baxış): bitən / az qalan məhsullar qırmızı nişanla yuxarıda. */
@Composable
fun StockScreen(state: OwnerState) {
    val model = state.stock
    val scope = rememberCoroutineScope()
    LaunchedEffect(model.search) {
        when {
            model.list == null -> model.load()
            model.search.trim() != model.query -> {
                delay(400)
                model.load()
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        val list = model.list
        val stats = list?.stats
        PhoneHeader("Anbar", stats?.let { "${it.all} məhsul · ${it.low} az qalıb · ${it.out} bitib" }) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.load() } }
        }
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        if (list == null || stats == null) {
            Pending(state.busy)
            return@Column
        }
        val rows = list.items
        LazyColumn(Modifier.fillMaxSize(), state = model.listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat(stats.low.toString(), "az qalıb", Modifier.weight(1f), if (stats.low > 0) Palette.Amber700 else Palette.Ink)
                    Stat(stats.out.toString(), "bitib", Modifier.weight(1f), if (stats.out > 0) Palette.Red600 else Palette.Ink)
                    Stat(
                        money(stats.valueCents), if (stats.unpriced > 0) "dəyər · ${stats.unpriced} qiymətsiz" else "anbarın dəyəri",
                        Modifier.weight(1.4f),
                    )
                }
            }
            item {
                OutlinedTextField(
                    model.search, { model.search = it.take(60) }, Modifier.fillMaxWidth().testTag("stock_search"),
                    placeholder = { Text("Məhsul axtar") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.Zinc500) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
                        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                    ),
                )
            }
            items(rows, key = { it.id }) { StockItem(it) }
            if (rows.isEmpty()) item { Empty(if (model.query.isEmpty()) "Stok məhsulu yoxdur." else "Məhsul tapılmadı.") }
            if (list.hasMore) {
                item {
                    SecondaryButton(
                        if (state.busy) "Yüklənir..." else "Daha çox", Modifier.fillMaxWidth().testTag("stock_more"), enabled = !state.busy,
                    ) { scope.launch { model.more() } }
                }
            }
        }
    }
}

@Composable
private fun StockItem(row: StockRow) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(Color.White)) {
        // Az qalanın solunda qırmızı zolaq
        Box(Modifier.width(5.dp).fillMaxHeight().background(if (row.low) Palette.Red600 else Color.Transparent))
        Row(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (row.low) {
                        Spacer(Modifier.width(6.dp))
                        Badge(if (row.out) "Bitib" else "Az qalıb", Palette.Red600, Palette.Red50, Modifier.testTag("stock_low"))
                    }
                }
                val supplier = listOfNotNull(row.supplier, if (row.low) row.supplierPhone else null).joinToString(" · ")
                if (supplier.isNotEmpty()) Text(supplier, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("${row.quantity} ${row.unit}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = if (row.low) Palette.Red600 else Palette.Ink, maxLines = 1)
                Text("min ${row.min} ${row.unit}", fontSize = 12.sp, color = Palette.Zinc500, maxLines = 1)
            }
        }
    }
}
