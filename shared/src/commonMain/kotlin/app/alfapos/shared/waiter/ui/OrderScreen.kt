package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import app.alfapos.shared.waiter.CartLine
import app.alfapos.shared.waiter.OrderDetail
import app.alfapos.shared.waiter.OrderLine
import app.alfapos.shared.waiter.TableCard
import kotlinx.coroutines.launch

/**
 * Masanın hesabı (kassanın PhoneCart-ı, ödənişsiz): yuxarıda yeni səbət, altında əvvəlki sifarişlər,
 * düymələr aşağıda — Qeyd, Menyu və "Mətbəxə göndər". Göndərmə gedərkən düymə bağlıdır.
 */
@Composable
fun OrderScreen(state: WaiterState, table: TableCard) {
    val scope = rememberCoroutineScope()
    val cart = state.cart
    val detail = state.detail
    var notesOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CartLine?>(null) }
    var moving by remember { mutableStateOf<OrderLine?>(null) }
    LaunchedEffect(table.id) { state.loadOrder(table) }

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader(
            table.name,
            detail?.let { "Açıq hesab: ${money(it.total)}" } ?: if (table.busy) "Hesab yüklənir..." else "Boş masa",
            onBack = { state.back() },
        ) {
            // Masanın bütün hesabı başqa masaya (kassanın "Masanı köçür"-ü)
            // Masanın hesab çeki (kassanın "Hesab çeki"): qəbz printerinə
            if (detail != null) {
                PhoneIcon(Icons.Filled.Print, "Hesab çeki", tint = if (state.printingCheck) Palette.Zinc400 else Palette.Zinc700) {
                    state.printCheck(table)
                }
            }
            if (detail?.tableId != null && !state.sending) PhoneIcon(Icons.Filled.SwapHoriz, "Masanı köçür") { state.startTransfer() }
        }
        state.error?.let { Banner(it, error = true) }
        state.printError?.let { Banner(it, error = true, tag = "print_error") { state.dismissPrintError() } }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "top") { Box(Modifier.height(2.dp)) }
            if (cart.lines.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (detail != null) "Yeni məhsul yoxdur. Əlavə etmək üçün Menyu düyməsinə basın." else "Səbət boşdur. Menyudan məhsul əlavə edin.",
                        color = Palette.Zinc500, fontSize = 15.sp, modifier = Modifier.padding(12.dp),
                    )
                }
            }
            // Siyahının surəti: göndərişdən sonra səbət dəyişəndə LazyColumn köhnə ölçü ilə oxumasın
            items(cart.lines.toList()) { line ->
                CartRow(line, enabled = !state.sending, onMinus = { cart.setQuantity(line, line.quantity - 1) }, onPlus = { cart.setQuantity(line, line.quantity + 1) }) {
                    editing = line
                }
            }
            if (detail != null) {
                item(key = "previous") { PreviousHeader(detail) }
                items(detail.lines, key = { "p${it.id}" }) { line ->
                    PreviousRow(line, onClick = if (line.cancelled || line.id <= 0 || state.sending) null else ({ moving = line }))
                }
            }
            item(key = "bottom") { Box(Modifier.height(6.dp)) }
        }
        Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cart.lines.isNotEmpty()) TotalRow("Yeni sifariş", money(cart.total), "cart_total", strong = true)
            if (detail != null) TotalRow("Hesab", money(detail.total), "order_total", strong = cart.lines.isEmpty())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(if (cart.notes.isBlank()) "Qeyd" else "Qeyd ✓", Modifier.weight(1f), icon = Icons.Filled.EditNote, enabled = !state.sending) { notesOpen = true }
                SecondaryButton("Menyu", Modifier.weight(1.3f), icon = Icons.AutoMirrored.Filled.MenuBook, enabled = !state.sending) { state.openMenu() }
            }
            PrimaryButton(
                if (state.sending) "Göndərilir..." else "Mətbəxə göndər",
                Modifier.fillMaxWidth().height(64.dp).testTag("send"),
                icon = Icons.Filled.Restaurant,
                enabled = !state.sending && cart.lines.isNotEmpty(),
            ) { scope.launch { state.send() } }
        }
    }

    if (state.leaving) {
        AlertDialog(
            onDismissRequest = { state.stayOnOrder() },
            title = { Text("Sifariş göndərilməyib", fontWeight = FontWeight.Black) },
            text = { Text("${table.name}: səbətdə mətbəxə göndərilməmiş məhsul var. Çıxsanız, silinəcək.", fontSize = 16.sp) },
            confirmButton = { TextButton(onClick = { state.stayOnOrder() }) { Text("Davam et", fontWeight = FontWeight.Bold, fontSize = 16.sp) } },
            dismissButton = { TextButton(onClick = { state.discardAndLeave() }) { Text("Sil və çıx", color = Palette.Red600, fontSize = 16.sp) } },
            containerColor = Color.White,
        )
    }
    if (notesOpen) {
        NoteDialog("Sifarişə qeyd", cart.notes, 255, onDismiss = { notesOpen = false }) { cart.notes = it }
    }
    editing?.let { line ->
        NoteDialog("${line.name}: qeyd", line.notes, 100, placeholder = "Məs. acı olmasın", onDismiss = { editing = null }) { cart.setNotes(line, it) }
    }
    moving?.let { line ->
        MoveDialog(line, onDismiss = { moving = null }) { quantity -> moving = null; state.startMoveItem(line, quantity) }
    }
}

@Composable
private fun TotalRow(label: String, value: String, tag: String, strong: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = if (strong) 18.sp else 15.sp, fontWeight = FontWeight.Bold, color = if (strong) Palette.Ink else Palette.Zinc500, modifier = Modifier.weight(1f))
        Text(value, fontSize = if (strong) 22.sp else 16.sp, fontWeight = FontWeight.Black, color = if (strong) Palette.Brand700 else Palette.Zinc700, modifier = Modifier.testTag(tag))
    }
}

/** Yeni səbətin sətri: ad, qeyd, məbləğ; sağda − say +. Sətrə toxunanda qeyd yazılır. */
@Composable
private fun CartRow(line: CartLine, enabled: Boolean, onMinus: () -> Unit, onPlus: () -> Unit, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).border(2.dp, Palette.Brand500, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onEdit).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(line.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Palette.Ink)
            line.subtitle?.let { Text(it, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2) }
            if (line.notes.isNotBlank()) Text("* ${line.notes}", fontSize = 13.sp, color = Palette.Amber700)
            Text(money(line.total), fontWeight = FontWeight.ExtraBold, color = Palette.Brand700)
        }
        QtyButton(Icons.Filled.Remove, "Azalt", enabled, onClick = onMinus)
        Text("${line.quantity}", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Palette.Brand700, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
        QtyButton(Icons.Filled.Add, "Artır", enabled, onClick = onPlus)
    }
}

@Composable
internal fun QtyButton(icon: ImageVector, label: String, enabled: Boolean = true, tag: String? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Brand50).border(1.dp, Palette.Brand100, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClickLabel = label, onClick = onClick).let { if (tag != null) it.testTag(tag) else it },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Palette.Brand700) }
}

/** Yeni məhsullarla əvvəlki sifarişlərin arasında xətt və başlıq (kassanın PreviousHeader-i). */
@Composable
private fun PreviousHeader(detail: OrderDetail) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(Palette.Zinc200))
        Text(
            "ƏVVƏLKİ SİFARİŞLƏR · ${detail.orderIds.size}" + (detail.since?.let { " · $it-dən" } ?: "") + (detail.waiter?.let { " · $it" } ?: ""),
            fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.weight(1f).height(1.dp).background(Palette.Zinc200))
    }
}

/** Masada artıq verilmiş məhsul (ləğv, hədiyyə kassadadır). Ləğv olunan üstündən xətlə. Toxunanda başqa masaya köçürmə. */
@Composable
private fun PreviousRow(line: OrderLine, onClick: (() -> Unit)?) {
    val strike = if (line.cancelled) TextDecoration.LineThrough else null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Zinc50).border(1.dp, Palette.Zinc100, RoundedCornerShape(12.dp))
            .let { if (onClick != null) it.clickable(onClickLabel = "Köçür", onClick = onClick) else it }.padding(10.dp).testTag("line_${line.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                line.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = strike,
                color = if (line.cancelled) Palette.Zinc400 else Palette.Ink,
            )
            line.detail?.let { Text(it, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2) }
            line.notes?.let { Text("* $it", fontSize = 13.sp, color = Palette.Amber700) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(money(line.total), fontWeight = FontWeight.ExtraBold, color = if (line.cancelled) Palette.Zinc400 else Palette.Brand700, textDecoration = strike)
                if (!line.cancelled && line.status != null) {
                    Text(
                        line.status, color = Palette.Zinc500, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(Palette.Zinc100).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Text("${line.quantity}", fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Zinc700, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 40.dp))
    }
}

@Composable
private fun NoteDialog(title: String, value: String, max: Int, placeholder: String? = null, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Black) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(max) }, modifier = Modifier.fillMaxWidth().testTag("note_field"),
                placeholder = placeholder?.let { { Text(it, color = Palette.Zinc400) } }, shape = RoundedCornerShape(12.dp),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()); onDismiss() }) { Text("Yadda saxla", fontWeight = FontWeight.Bold, fontSize = 16.sp) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Bağla", fontSize = 16.sp) } },
        containerColor = Color.White,
    )
}

/** Məhsulun başqa masaya köçürülməsi (kassanın ReturnDialog-undakı "Başqa masaya köçür"): neçə ədəd köçür. */
@Composable
private fun MoveDialog(line: OrderLine, onDismiss: () -> Unit, onMove: (Int) -> Unit) {
    var quantity by remember { mutableStateOf(line.quantity) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(line.name, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                line.detail?.let { Text(it, fontSize = 14.sp, color = Palette.Zinc500) }
                Text("Neçə ədəd köçürülsün?", fontSize = 16.sp, color = Palette.Zinc700)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QtyButton(Icons.Filled.Remove, "Azalt", enabled = quantity > 1) { quantity-- }
                    Text(
                        "$quantity", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Palette.Brand700, textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 56.dp).testTag("move_quantity"),
                    )
                    QtyButton(Icons.Filled.Add, "Artır", enabled = quantity < line.quantity) { quantity++ }
                    Text(" / ${line.quantity}", fontSize = 16.sp, color = Palette.Zinc500)
                }
                SecondaryButton("Başqa masaya köçür", Modifier.fillMaxWidth(), icon = Icons.Filled.SwapHoriz) { onMove(quantity) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Bağla", fontSize = 16.sp) } },
        containerColor = Color.White,
    )
}
