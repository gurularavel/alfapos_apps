package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.waiter.TableCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Masalar (kassanın telefondakı TablesScreen-i): zallar üzrə, dolu masada açıq hesabın məbləği və ofisiant.
 * Lövhə açılanda və 15 saniyədən bir yenilənir. Masaya toxunanda onun hesabı açılır.
 */
@Composable
fun TablesScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        state.refreshTables()
        while (true) {
            delay(15_000)
            state.refreshTables(quiet = true)
        }
    }
    val zones = state.tables.groupBy { it.zone.orEmpty() }
    var zone by remember { mutableStateOf<String?>(null) }
    val current = zone?.takeIf { it in zones } ?: zones.keys.firstOrNull().orEmpty()

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Masalar", listOfNotNull(state.staff?.name, state.shop.ifBlank { null }).joinToString(" · ")) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { scope.launch { state.refreshTables() } }
            PhoneIcon(Icons.AutoMirrored.Filled.Logout, "Çıxış") { scope.launch { state.logout() } }
        }
        state.notice?.let { Banner(it, error = false) }
        state.error?.let { Banner(it, error = true) }
        if (zones.size > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                zones.keys.forEach { z -> Chip(z.ifEmpty { "Zal" }, z == current) { zone = z } }
            }
        }
        when {
            state.tables.isEmpty() && state.busy -> Hint("Masalar yüklənir...")
            state.tables.isEmpty() && state.menu.tables.isEmpty() && state.error == null ->
                Hint("Masa yoxdur. Masaları saytda Ayarlar → Masalar bölməsində yaradın.")
        }
        LazyVerticalGrid(
            GridCells.Adaptive(100.dp),
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(zones[current].orEmpty(), key = { it.id }) { table ->
                val pending = if (state.cart.tableId == table.id) state.cart.count else 0
                TableTile(table, pending) { state.openTable(table) }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.Zinc500, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
}

/** Dolu masa — sarı (məbləğ, ofisiant), boş — ağ. Göndərilməmiş səbəti olan masada "Səbət · n" nişanı. */
@Composable
private fun TableTile(table: TableCard, pending: Int, onClick: () -> Unit) {
    val busy = table.busy
    Column(
        Modifier.height(108.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (busy) Palette.Amber50 else Color.White)
            .border(2.dp, if (busy) Palette.Amber700.copy(alpha = 0.5f) else Palette.Zinc200, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(10.dp).testTag("table_${table.id}"),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(table.name, fontSize = 20.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = Palette.Ink)
        if (busy) {
            Text(money(table.total), fontWeight = FontWeight.ExtraBold, color = Palette.Amber700, fontSize = 17.sp)
            Text(table.waiter.orEmpty(), color = Palette.Zinc500, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text("Boş", color = Palette.Brand600, fontWeight = FontWeight.Bold)
        }
        if (pending > 0) {
            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Brand500).padding(horizontal = 8.dp, vertical = 1.dp)) {
                Text("Səbət · $pending", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
