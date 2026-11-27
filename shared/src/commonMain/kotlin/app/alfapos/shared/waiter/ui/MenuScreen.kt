package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.waiter.MenuItem
import app.alfapos.shared.waiter.TableCard

/**
 * Menyu (kassanın PhoneMenu-su): axtarış, kateqoriya düymələri, məhsul sətirləri (− say +).
 * Aşağıdakı zolaq səbətə (masanın hesabına) qaytarır.
 */
@Composable
fun MenuScreen(state: WaiterState, table: TableCard) {
    val cart = state.cart
    val menu = state.menu
    val search = state.menuSearch.trim()
    val items = menu.items
        .filter { search.isEmpty() || it.name.contains(search, ignoreCase = true) }
        .filter { search.isNotEmpty() || state.menuCategory == null || it.categoryId == state.menuCategory }

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader(table.name, "Menyu", onBack = { state.backToOrder() })
        OutlinedTextField(
            value = state.menuSearch, onValueChange = { state.menuSearch = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 52.dp).testTag("menu_search"),
            placeholder = { Text("Məhsul axtar...", color = Palette.Zinc400, fontSize = 16.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.Zinc500) },
            trailingIcon = if (state.menuSearch.isNotEmpty()) ({ IconButton(onClick = { state.menuSearch = "" }) { Icon(Icons.Filled.Close, "Təmizlə") } }) else null,
            shape = RoundedCornerShape(12.dp), textStyle = TextStyle(fontSize = 17.sp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
            ),
        )
        if (menu.categories.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip("Hamısı", state.menuCategory == null) { state.menuCategory = null; state.menuSearch = "" }
                menu.categories.forEach { c -> Chip(c.name, state.menuCategory == c.id) { state.menuCategory = c.id; state.menuSearch = "" } }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (items.isEmpty()) item { Text("Məhsul tapılmadı.", color = Palette.Zinc500, modifier = Modifier.padding(16.dp)) }
            items(items, key = { it.id }) { item ->
                val count = cart.quantity(item.id)
                // − yalnız qeydsiz tək sətirdə: qeydli sətirlər səbətdə dəyişilir
                val simple = cart.lines.singleOrNull { it.menuItemId == item.id }?.takeIf { it.notes.isBlank() }
                MenuRow(item, count, onMinus = simple?.let { line -> { cart.setQuantity(line, line.quantity - 1) } }) { cart.add(item) }
            }
        }
        if (cart.count > 0) {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(12.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Brand500)
                    .clickable { state.backToOrder() }.heightIn(min = 58.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.ShoppingCart, null, tint = Color.White)
                Text("Səbət · ${cart.count}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                Text(money(cart.total), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

/** Məhsul sətri: toxunanda əlavə olunur; səbətdə varsa sayı görünür. Bitmiş məhsul boz, əlavə olunmur. */
@Composable
private fun MenuRow(item: MenuItem, count: Int, onMinus: (() -> Unit)?, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).background(if (item.soldOut) Palette.Zinc50 else Color.White)
            .border(if (count > 0) 2.dp else 1.dp, if (count > 0) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(12.dp))
            .clickable(enabled = !item.soldOut, onClick = onAdd).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (item.soldOut) Palette.Zinc400 else Palette.Ink)
            if (item.soldOut) Text("Bitib", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.Red600)
            else Text(money(item.price), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Brand700)
        }
        if (onMinus != null) QtyButton(Icons.Filled.Remove, "Azalt", onClick = onMinus)
        if (count > 0) Text("$count", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Palette.Brand700, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
        if (!item.soldOut) QtyButton(Icons.Filled.Add, "Əlavə et", tag = "add_${item.id}", onClick = onAdd)
    }
}
