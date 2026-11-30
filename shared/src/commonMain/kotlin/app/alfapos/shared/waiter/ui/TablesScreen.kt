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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.money
import app.alfapos.shared.waiter.TableCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Masalar (kassanın telefondakı TablesScreen-i): zallar üzrə, dolu masada açıq hesabın məbləği və ofisiant.
 * Lövhə açılanda və 15 saniyədən bir, ofisiant çağırışları 5 saniyədən bir (kassa kimi) yenilənir.
 * Köçürmə rejimində yuxarıda qara zolaq, mənbə masa solğun; toxunulan masa hədəf olur.
 */
@Composable
fun TablesScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { state.refreshTables() }
    // Fon yeniləmələri yalnız tətbiq önədə olanda (fonda batareya və trafik getməsin); qayıdanda dərhal yenilənir
    var returned by remember { mutableStateOf(false) }
    LaunchedEffect(state.foreground) {
        if (!state.foreground) {
            returned = true
            return@LaunchedEffect
        }
        if (returned) state.refreshTables(quiet = true)
        while (true) {
            delay(15_000)
            state.refreshTables(quiet = true)
        }
    }
    LaunchedEffect(state.foreground) {
        while (state.foreground) {
            state.pollCalls()
            delay(5_000)
        }
    }
    val zones = state.tables.groupBy { it.zone.orEmpty() }
    val move = state.moving
    val from = state.transferring
    val source = from?.id ?: move?.fromTableId
    // Köçürmədə mənbə masanın zalı açılır
    var zone by remember(source) { mutableStateOf(state.tables.firstOrNull { it.id == source }?.zone) }
    val current = zone?.takeIf { it in zones } ?: zones.keys.firstOrNull().orEmpty()

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Masalar", listOfNotNull(state.staff?.name, state.shop.ifBlank { null }).joinToString(" · ")) {
            if (state.canReserve) PhoneIcon(Icons.Filled.EventNote, "Rezervlər") { state.openReservations() }
            CallsIcon(state.calls.size) { state.openCalls() }
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { scope.launch { state.refreshTables() } }
            TablesMenu(state)
        }
        if (state.calls.isNotEmpty()) CallsBanner(state)
        if (from != null) ModeBanner("${from.name} köçürülür — hədəf masaya toxunun (dolu masa seçilsə hesablar birləşir)") { state.clearModes() }
        if (move != null) ModeBanner("${move.quantity} × ${move.title} köçürülür — hədəf masaya toxunun") { state.clearModes() }
        state.notice?.let { Banner(it, error = false) }
        state.error?.let { Banner(it, error = true) }
        state.printError?.let { Banner(it, error = true, tag = "print_error") { state.dismissPrintError() } }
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
        val calling = state.calls.mapNotNull { it.tableId }.toSet()
        LazyVerticalGrid(
            GridCells.Adaptive(100.dp),
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(zones[current].orEmpty(), key = { it.id }) { table ->
                val pending = if (state.cart.tableId == table.id) state.cart.count else 0
                Box(Modifier.alpha(if (table.id == source) 0.4f else 1f)) {
                    TableTile(table, pending, calling = table.id in calling) { scope.launch { state.tapTable(table) } }
                }
            }
        }
    }

    state.merging?.let { target ->
        AlertDialog(
            onDismissRequest = { state.cancelMerge() },
            title = { Text("Hesablar birləşdirilsin?", fontWeight = FontWeight.Black) },
            text = { Text("${target.name} doludur. ${from?.name.orEmpty()} hesabı bu masanın hesabına əlavə olunacaq.", fontSize = 16.sp) },
            confirmButton = { TextButton(onClick = { scope.launch { state.confirmMerge() } }) { Text("Birləşdir", fontWeight = FontWeight.Bold, fontSize = 16.sp) } },
            dismissButton = { TextButton(onClick = { state.cancelMerge() }) { Text("Ləğv et", fontSize = 16.sp) } },
            containerColor = Color.White,
        )
    }
}

/** Başlığın "⋮" menyusu: Printerlər (admin PIN-i istənmir), Yeniləməni yoxla (varsa) və Çıxış. */
@Composable
private fun TablesMenu(state: WaiterState) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Box {
        PhoneIcon(Icons.Filled.MoreVert, "Daha çox") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Color.White) {
            DropdownMenuItem(
                text = { Text("Printerlər", fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.Filled.Print, null, tint = Palette.Zinc700) },
                onClick = { open = false; state.openPrinters() },
            )
            state.updates?.let { updates ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(if (updates.checking) "Yoxlanılır..." else "Yeniləməni yoxla", fontSize = 16.sp)
                            Text("Versiya ${updates.version}", fontSize = 12.sp, color = Palette.Zinc500)
                        }
                    },
                    leadingIcon = { Icon(Icons.Filled.Refresh, null, tint = Palette.Zinc700) },
                    enabled = !updates.checking,
                    onClick = { open = false; updates.checkNow() },
                    modifier = Modifier.testTag("menu_update"),
                )
            }
            DropdownMenuItem(
                text = { Text("Çıxış", fontSize = 16.sp) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Palette.Zinc700) },
                onClick = { open = false; scope.launch { state.logout() } },
            )
        }
    }
}

/** Zəng ikonu: cavabsız çağırış varsa qırmızı, üstündə say. */
@Composable
private fun CallsIcon(count: Int, onClick: () -> Unit) {
    Box {
        PhoneIcon(Icons.Filled.NotificationsActive, "Çağırışlar", tint = if (count > 0) Palette.Red600 else Palette.Zinc700, onClick = onClick)
        if (count > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp).size(18.dp).clip(CircleShape).background(Palette.Red600)
                    .testTag("calls_badge"),
                contentAlignment = Alignment.Center,
            ) { Text("$count", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black) }
        }
    }
}

/** Qırmızı zolaq: hansı masa çağırır. Toxunanda çağırışlar ekranı açılır. */
@Composable
private fun CallsBanner(state: WaiterState) {
    val first = state.calls.first()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Red600)
            .clickable { state.openCalls() }.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp).testTag("calls_banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.NotificationsActive, null, tint = Color.White)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text("${first.title} çağırır · ${first.time}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.calls.size > 1) Text("və daha ${state.calls.size - 1} masa", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color.White)
    }
}

/** Köçürmə rejiminin qara zolağı (kassa kimi) və "Ləğv et". */
@Composable
private fun ModeBanner(text: String, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Ink)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).testTag("mode_banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.SwapHoriz, null, tint = Color.White)
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.15f)).clickable(onClick = onCancel)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Ləğv et", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.Zinc500, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
}

/** Dolu masa — sarı (məbləğ, ofisiant), boş — ağ, çağıran masa — qırmızı haşiyə. Göndərilməmiş səbəti olan masada "Səbət · n". */
@Composable
private fun TableTile(table: TableCard, pending: Int, calling: Boolean, onClick: () -> Unit) {
    val busy = table.busy
    val border = when {
        calling -> Palette.Red600
        busy -> Palette.Amber700.copy(alpha = 0.5f)
        else -> Palette.Zinc200
    }
    Column(
        Modifier.height(108.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (busy) Palette.Amber50 else Color.White)
            .border(if (calling) 3.dp else 2.dp, border, RoundedCornerShape(18.dp))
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
