package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import app.alfapos.shared.waiter.Dates
import app.alfapos.shared.waiter.Lunch
import app.alfapos.shared.waiter.MenuItem
import app.alfapos.shared.waiter.Option
import app.alfapos.shared.waiter.TableCard

/**
 * Menyu (kassanın PhoneMenu-su): axtarış, kateqoriya düymələri, məhsul sətirləri (− say +).
 * "Hamısı" seçilib axtarış boşdursa yuxarıda bu saatda satılan biznes lunch dəstləri (kassa kimi).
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
    val lunches = if (state.menuCategory == null && search.isEmpty()) menu.lunchesOnSale(Dates.time()) else emptyList()

    Box(Modifier.fillMaxSize()) {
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
                if (items.isEmpty() && lunches.isEmpty()) item { Text("Məhsul tapılmadı.", color = Palette.Zinc500, modifier = Modifier.padding(16.dp)) }
                items(lunches, key = { "l${it.id}" }) { lunch ->
                    LunchRow(lunch, cart.lunchQuantity(lunch.id)) { state.lunchPicker = lunch }
                }
                items(items, key = { it.id }) { item ->
                    val count = cart.quantity(item.id)
                    // − yalnız seçimsiz məhsulun qeydsiz tək sətrində: qalanları səbətdə dəyişilir
                    val simple = cart.lines.singleOrNull { it.menuItemId == item.id }?.takeIf { it.notes.isBlank() && !item.needsPicker }
                    MenuRow(item, count, onMinus = simple?.let { line -> { cart.setQuantity(line, line.quantity - 1) } }) {
                        if (item.needsPicker) state.picker = item else cart.add(item)
                    }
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
        state.lunchPicker?.let { lunch ->
            LunchPicker(lunch, onClose = { state.lunchPicker = null }) { excluded ->
                cart.addLunch(lunch, excluded)
                state.lunchPicker = null
            }
        }
        state.picker?.let { item ->
            ItemPicker(item, onClose = { state.picker = null }) { variant, addons, half, quantity, notes ->
                cart.add(item, variant, addons, half, quantity, notes)
                state.picker = null
            }
        }
    }
}

/**
 * Məhsul seçimi (kassanın ItemPicker-i, telefonda aşağıdan açılan vərəq): variant, porsiya, əlavələr, say, qeyd.
 * Qiymət yalnız ön baxışdır: serverə id-lər gedir, məbləği server hesablayır.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemPicker(
    item: MenuItem,
    onClose: () -> Unit,
    onAdd: (variant: Option?, addons: List<Option>, half: Boolean, quantity: Int, notes: String) -> Unit,
) {
    var variant by remember(item.id) { mutableStateOf(item.variants.firstOrNull()) }
    val addons = remember(item.id) { mutableStateListOf<Option>() }
    var half by remember(item.id) { mutableStateOf(false) }
    var quantity by remember(item.id) { mutableStateOf(1) }
    var notes by remember(item.id) { mutableStateOf("") }
    val unit = item.unitPrice(variant, addons, half)

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = null, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color.White)
                .clickable(interactionSource = null, indication = null) {}.systemBarsPadding().testTag("picker"),
        ) {
            Text(
                item.name, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp),
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                if (item.variants.isNotEmpty()) {
                    PickerTitle("Variant")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.variants.forEach { v -> Chip("${v.name} · ${money(v.price)}", variant?.id == v.id) { variant = v } }
                    }
                }
                if (item.halfPrice != null) {
                    PickerTitle("Porsiya")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Tam", !half) { half = false }
                        Chip("Yarım", half) { half = true }
                    }
                }
                if (item.addons.isNotEmpty()) {
                    PickerTitle("Əlavələr")
                    item.addons.forEach { a ->
                        val on = addons.any { it.id == a.id }
                        val toggle = { if (on) addons.removeAll { it.id == a.id } else addons.add(a) }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable { toggle() }.testTag("addon_${a.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = { toggle() })
                            Text(a.name, Modifier.weight(1f), fontSize = 17.sp, color = Palette.Ink)
                            Text("+" + money(a.price), color = Palette.Zinc500, fontSize = 15.sp, modifier = Modifier.padding(end = 4.dp))
                        }
                    }
                }
                PickerTitle("Say")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QtyButton(Icons.Filled.Remove, "Azalt", enabled = quantity > 1) { quantity-- }
                    Text("$quantity", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Palette.Ink, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
                    QtyButton(Icons.Filled.Add, "Artır", enabled = quantity < 999) { quantity++ }
                }
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it.take(100) }, singleLine = true, label = { Text("Qeyd") },
                    placeholder = { Text("Məs. soğansız", color = Palette.Zinc400) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200),
                )
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Bağla", Modifier.weight(1f), onClick = onClose)
                PrimaryButton("Əlavə et · ${money(unit * quantity)}", Modifier.weight(2f).testTag("picker_add")) {
                    onAdd(variant, addons.toList(), half, quantity, notes)
                }
            }
        }
    }
}

/**
 * Biznes lunch (kassanın LunchPicker-i, telefonda aşağıdan açılan vərəq): müştərinin istəmədiyi yeməyin işarəsi
 * götürülür, qiymət dəyişmir. Bütün yeməklər çıxarılsa əlavə etmək olmur.
 */
@Composable
private fun LunchPicker(lunch: Lunch, onClose: () -> Unit, onAdd: (excluded: List<Long>) -> Unit) {
    val excluded = remember(lunch.id) { mutableStateListOf<Long>() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = null, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color.White)
                .clickable(interactionSource = null, indication = null) {}.systemBarsPadding().testTag("lunch_picker"),
        ) {
            Text(
                lunch.name, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp),
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                Text("Müştəri istəmədiyi yeməyi çıxarın (qiymət dəyişmir).", color = Palette.Zinc500, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                lunch.dishes.forEach { dish ->
                    val on = dish.id !in excluded
                    val toggle = { if (on) excluded.add(dish.id) else excluded.remove(dish.id) }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable { toggle() }.testTag("dish_${dish.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = { toggle() })
                        Text(dish.name, Modifier.weight(1f), fontSize = 17.sp, color = if (on) Palette.Ink else Palette.Zinc400)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Bağla", Modifier.weight(1f), onClick = onClose)
                PrimaryButton("Əlavə et · ${money(lunch.price)}", Modifier.weight(2f).testTag("lunch_add"), enabled = excluded.size < lunch.dishes.size) {
                    onAdd(excluded.toList())
                }
            }
        }
    }
}

/** Biznes lunch sətri: tərkibi və dəstin qiyməti; toxunanda seçim pəncərəsi açılır. */
@Composable
private fun LunchRow(lunch: Lunch, count: Int, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
            .border(if (count > 0) 2.dp else 1.dp, if (count > 0) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).testTag("lunch_${lunch.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Biznes lunch", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Palette.Brand700,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Brand50).padding(horizontal = 6.dp, vertical = 1.dp),
            )
            Text(lunch.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Palette.Ink)
            Text(lunch.dishes.joinToString(", ") { it.name }, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(money(lunch.price), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Brand700)
        }
        if (count > 0) Text("$count", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Palette.Brand700, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
        QtyButton(Icons.Filled.Add, "Əlavə et", onClick = onOpen)
    }
}

@Composable
private fun PickerTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Palette.Zinc700, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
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
            else Text(money(item.variants.firstOrNull()?.price ?: item.price), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Brand700)
        }
        if (onMinus != null) QtyButton(Icons.Filled.Remove, "Azalt", onClick = onMinus)
        if (count > 0) Text("$count", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Palette.Brand700, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 36.dp))
        if (!item.soldOut) QtyButton(Icons.Filled.Add, "Əlavə et", tag = "add_${item.id}", onClick = onAdd)
    }
}
