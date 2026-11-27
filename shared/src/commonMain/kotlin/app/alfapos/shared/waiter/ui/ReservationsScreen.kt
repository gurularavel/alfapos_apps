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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.waiter.Dates
import app.alfapos.shared.waiter.RESERVATION_STATUSES
import app.alfapos.shared.waiter.Reservation
import app.alfapos.shared.waiter.ReservationDraft
import app.alfapos.shared.waiter.ReservationTable
import kotlinx.coroutines.launch

/**
 * Rezervlər (kassanın Reservations.kt-i, telefona uyğun): seçilmiş günün rezervləri, "Gəldi" düyməsi, yeni rezerv.
 * Sətrə toxunanda rezerv forması açılır. Bölmə yalnız RESERVATIONS icazəsi ilə görünür.
 */
@Composable
fun ReservationsScreen(state: WaiterState) {
    val draft = state.reservationDraft
    if (draft != null) {
        ReservationFormScreen(state, draft)
        return
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (state.reservationDay == null) state.loadReservations() }
    val date = state.reservationDate
    val today = Dates.today()
    val tomorrow = Dates.shift(today, 1)

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Rezervlər", Dates.title(date, today) + if (date == today || date == tomorrow) " · ${Dates.shown(date)}" else "", onBack = { state.back() })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Əvvəlki gün") { scope.launch { state.showReservationsOf(Dates.shift(date, -1)) } }
            Chip("Bu gün", date == today) { scope.launch { state.showReservationsOf(today) } }
            Chip("Sabah", date == tomorrow) { scope.launch { state.showReservationsOf(tomorrow) } }
            Spacer(Modifier.weight(1f))
            PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Növbəti gün") { scope.launch { state.showReservationsOf(Dates.shift(date, 1)) } }
        }
        state.notice?.let { Banner(it, error = false) }
        state.error?.let { Banner(it, error = true) }
        val list = state.reservationDay?.reservations
        when {
            list == null -> Hint(if (state.busy) "Rezervlər yüklənir..." else "Rezervlər açılmadı.")
            list.isEmpty() -> Hint(if (date == today) "Bu gün üçün rezerv yoxdur" else "${Dates.title(date, today)} üçün rezerv yoxdur")
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list.orEmpty(), key = { it.id }) { r ->
                ReservationRow(r, onOpen = { state.editReservation(r) }) { status -> scope.launch { state.setReservationStatus(r, status) } }
            }
        }
        Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
            PrimaryButton("Yeni rezerv", Modifier.fillMaxWidth(), icon = Icons.Filled.Add) { state.newReservation() }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.Zinc500, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
}

@Composable
private fun ReservationRow(r: Reservation, onOpen: () -> Unit, onStatus: (String) -> Unit) {
    val cancelled = r.status == "cancelled"
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 12.dp).testTag("reservation_${r.id}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(r.time.ifBlank { "—" }, fontSize = 22.sp, fontWeight = FontWeight.Black, color = if (cancelled) Palette.Zinc400 else Palette.Ink)
        Column(Modifier.weight(1f)) {
            Text(r.customerName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (cancelled) Palette.Zinc400 else Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            r.phone?.let { Text(it, color = Palette.Zinc500, fontSize = 14.sp) }
            Text("${r.people} nəfər · ${r.tableLabel}", color = Palette.Zinc500, fontSize = 14.sp)
            r.notes?.let { Text(it, color = Palette.Zinc500, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        when {
            r.status == "arrived" -> Badge("Gəldi", Palette.Brand100, Palette.Brand700)
            r.status == "cancelled" -> Badge("Ləğv", Palette.Zinc100, Palette.Zinc500)
            // Vaxtı oxunmayan rezervdə "Gəldi" yoxdur: əvvəl formada tarix seçilir
            !r.hasTime -> Unit
            else -> Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Palette.Brand500).clickable { onStatus("arrived") }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) { Text("Gəldi", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }
}

@Composable
private fun Badge(text: String, background: Color, color: Color) {
    Text(
        text, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(background).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * Rezerv forması (kassanın ReservationForm-u, telefonda bir sütun): masa, tarix, saat (30 dəqiqəlik düymələr),
 * müştəri, nəfər (−/+), status, qeyd. Eyni masada ±2 saatda başqa rezerv varsa xəbərdarlıq.
 */
@Composable
private fun ReservationFormScreen(state: WaiterState, draft: ReservationDraft) {
    val scope = rememberCoroutineScope()
    val tables = state.reservationDay?.tables.orEmpty()
    val editing = state.reservationId
    var confirmDelete by remember(editing) { mutableStateOf(false) }
    fun update(change: ReservationDraft) {
        state.reservationDraft = change
    }
    val today = Dates.today()
    val tomorrow = Dates.shift(today, 1)
    val chosen = tables.firstOrNull { it.id == draft.tableId }
    val clash = draft.clash(chosen, editing)

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader(if (editing == null) "Yeni rezerv" else "Rezerv", Dates.title(draft.date, today) + " · " + draft.time, onBack = { state.back() })
        state.error?.let { Banner(it, error = true) }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label("Masa")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Masasız", draft.tableId == null) { update(draft.copy(tableId = null)) }
                tables.forEach { t -> Chip(tableChip(t), draft.tableId == t.id) { update(pickTable(draft, t, editing == null)) } }
            }

            Label("Tarix")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Bu gün", draft.date == today) { update(draft.copy(date = today)) }
                Chip("Sabah", draft.date == tomorrow) { update(draft.copy(date = tomorrow)) }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).border(1.dp, Palette.Zinc200, RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Əvvəlki gün") { update(draft.copy(date = Dates.shift(draft.date, -1))) }
                Text(Dates.shown(draft.date), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Palette.Ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Növbəti gün") { update(draft.copy(date = Dates.shift(draft.date, 1))) }
            }

            Label("Saat · ${draft.time}")
            val slots = (9..23).flatMap { h -> listOf("${h.toString().padStart(2, '0')}:00", "${h.toString().padStart(2, '0')}:30") }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                slots.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { slot ->
                            val on = slot == draft.time
                            Box(
                                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Palette.Brand500 else Color.White)
                                    .border(1.dp, if (on) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(10.dp)).clickable { update(draft.copy(time = slot)) },
                                contentAlignment = Alignment.Center,
                            ) { Text(slot, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (on) Color.White else Palette.Zinc700) }
                        }
                        repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            clash?.let {
                Text(
                    "Bu masada həmin gün ${it.time}-da ${it.name} adına rezerv var.", color = Palette.Amber700, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Palette.Amber50).padding(10.dp),
                )
            }

            FormField(draft.customerName, { update(draft.copy(customerName = it.take(120))) }, "Müştəri adı *", "reservation_name")
            FormField(draft.phone, { update(draft.copy(phone = it.take(30))) }, "Telefon", "reservation_phone", KeyboardType.Phone)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Label("Nəfər", Modifier.weight(1f))
                QtyButton(Icons.Filled.Remove, "Azalt", enabled = draft.people > 1) { update(draft.copy(people = maxOf(1, draft.people - 1))) }
                Text("${draft.people}", fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 40.dp).testTag("reservation_people"))
                QtyButton(Icons.Filled.Add, "Artır", enabled = draft.people < 100) { update(draft.copy(people = minOf(100, draft.people + 1))) }
            }
            Label("Status")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RESERVATION_STATUSES.forEach { (key, label) -> Chip(label, draft.status == key) { update(draft.copy(status = key)) } }
            }
            FormField(draft.notes, { update(draft.copy(notes = it.take(255))) }, "Qeyd", "reservation_notes")
        }
        Row(Modifier.fillMaxWidth().background(Color.White).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing != null) {
                SecondaryButton(if (confirmDelete) "Silinsin?" else "Sil", danger = true, enabled = !state.busy) {
                    if (confirmDelete) scope.launch { state.deleteReservation() } else confirmDelete = true
                }
            }
            PrimaryButton("Saxla", Modifier.weight(1f), enabled = !state.busy) { scope.launch { state.saveReservation() } }
        }
    }
}

private fun tableChip(t: ReservationTable): String = if (t.seats > 0) "${t.label} · ${t.seats}" else t.label

/** Yeni rezervdə masa seçiləndə nəfər masanın yer sayını keçmir (kassa kimi). */
private fun pickTable(draft: ReservationDraft, table: ReservationTable, isNew: Boolean): ReservationDraft =
    draft.copy(tableId = table.id, people = if (isNew && table.seats > 0 && draft.people > table.seats) table.seats else draft.people)

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, fontWeight = FontWeight.Bold, color = Palette.Zinc700, fontSize = 15.sp, modifier = modifier)
}

@Composable
private fun FormField(value: String, onChange: (String) -> Unit, label: String, tag: String, keyboard: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth().testTag(tag), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
        ),
    )
}
