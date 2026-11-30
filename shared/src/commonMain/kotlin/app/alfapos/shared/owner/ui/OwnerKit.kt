package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import app.alfapos.shared.owner.Period
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.waiter.Dates

/* Sahib ekranlarının ortaq parçaları: dövr seçimi, nişanlar, kiçik statistika, yüklənmə yeri. */

/**
 * Dövr: hazır aralıqlar (Bu gün … Bu il) və ya "Tarix seç": il + ay çipləri (bütöv ay / il bir toxunuşla),
 * başlanğıc və son gün üçün oxlar və təqvim.
 * [today] testlərdə sabit gün vermək üçündür.
 */
class PeriodModel(private val today: () -> String = { Dates.today() }) {
    var period: Period by mutableStateOf(Period.Today)
        private set
    var from: String by mutableStateOf(today())
        private set
    var to: String by mutableStateOf(from)
        private set

    /** Çipə toxunanda (seçilmişə də) hazır aralıq bu günə görə yenidən hesablanır. */
    fun choose(next: Period) {
        period = next
        refresh()
    }

    /**
     * Ekran / tətbiq yenidən açılanda: gecə yarısı keçibsə "Bu gün" köhnə günü göstərməsin.
     * Öz seçdiyi tarix ("Tarix seç") dəyişmir. Aralıq eynidirsə state toxunulmur (yenidən yükləmə olmur).
     */
    fun refresh() {
        if (period == Period.Custom) return
        val (f, t) = period.range(today())
        if (from != f) from = f
        if (to != t) to = t
    }

    /** Başlanğıcı bir gün sürüşdürür; son gündən sonraya keçərsə son gün də gəlir. */
    fun stepFrom(days: Int) {
        val next = Dates.shift(from, days)
        if (next > today()) return
        from = next
        if (from > to) to = from
    }

    fun stepTo(days: Int) {
        val next = Dates.shift(to, days)
        if (next > today()) return
        to = next
        if (to < from) from = to
    }

    /** Təqvimdən seçilən başlanğıc: gələcək gün götürülmür, son gündən sonradırsa son gün də gəlir. */
    fun pickFrom(day: String) {
        if (day > today()) return
        from = day
        if (from > to) to = from
    }

    fun pickTo(day: String) {
        if (day > today()) return
        to = day
        if (to < from) from = to
    }

    /** Ay seçicisində göstərilən il (oxlarla dəyişir, bu ildən sonraya keçmir). */
    var year: Int by mutableStateOf(today().take(4).toInt())
        private set

    fun stepYear(delta: Int) {
        val next = year + delta
        if (next > today().take(4).toInt() || next < 2000) return
        year = next
    }

    /** Bütöv ay: ayın 1-i — son günü (bu aydırsa bu günə qədər). Gələcək ay seçilmir. */
    fun chooseMonth(month: Int) {
        val first = Dates.firstOf(year, month)
        if (first > today()) return
        from = first
        to = minOf(Dates.monthEnd(first), today())
    }

    /** Bütöv il: 1 yanvar — 31 dekabr (bu ildirsə bu günə qədər). */
    fun chooseYear() {
        from = Dates.firstOf(year, 1)
        to = minOf(Dates.monthEnd(Dates.firstOf(year, 12)), today())
    }

    /** Ay çipi seçilmiş görünsün: aralıq həmin ayın özüdürsə. */
    fun isMonth(month: Int): Boolean {
        val first = Dates.firstOf(year, month)
        return from == first && to == minOf(Dates.monthEnd(first), today())
    }

    val isYear: Boolean get() = from == Dates.firstOf(year, 1) && to == minOf(Dates.monthEnd(Dates.firstOf(year, 12)), today())

    fun isFuture(month: Int): Boolean = Dates.firstOf(year, month) > today()

    val todayMillis: Long get() = Dates.utcMillis(today()) ?: 0L

    fun reset() {
        period = Period.Today
        from = today()
        to = from
    }

    /** "01.11.2026 — 27.11.2026" və ya bir gün. */
    val label: String get() = if (from == to) Dates.shown(from) else Dates.shown(from) + " — " + Dates.shown(to)

    companion object {
        val MONTHS = listOf("Yan", "Fev", "Mar", "Apr", "May", "İyn", "İyl", "Avq", "Sen", "Okt", "Noy", "Dek")
    }
}

@Composable
internal fun PeriodPicker(model: PeriodModel) {
    Column(Modifier.fillMaxWidth().background(Color.White).padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Period.entries.forEach { p -> Chip(p.title, model.period == p) { model.choose(p) } }
        }
        if (model.period == Period.Custom) {
            Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MonthGrid(model)
                DateStepper("Başlanğıc", model.from, "from", model::stepFrom, model::pickFrom, model.todayMillis)
                DateStepper("Son", model.to, "to", model::stepTo, model::pickTo, model.todayMillis)
            }
        }
    }
}

/** İl (oxlarla) + 12 ay: bir toxunuşla bütöv ay və ya bütöv il. */
@Composable
private fun MonthGrid(model: PeriodModel) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Zinc50).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.testTag("year_prev")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Əvvəlki il") { model.stepYear(-1) } }
            Text(model.year.toString(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            Box(Modifier.testTag("year_next")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Növbəti il") { model.stepYear(1) } }
            Box(Modifier.weight(1f))
            SmallChip("Bütün il", model.isYear, enabled = true, Modifier.testTag("year_all")) { model.chooseYear() }
        }
        (0 until 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..6).forEach { col ->
                    val month = row * 6 + col
                    SmallChip(PeriodModel.MONTHS[month - 1], model.isMonth(month), enabled = !model.isFuture(month), Modifier.weight(1f).testTag("month_$month")) {
                        model.chooseMonth(month)
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallChip(text: String, active: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (active) Palette.Brand500 else Color.White)
            .border(1.dp, if (active) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            color = when {
                active -> Color.White
                enabled -> Palette.Zinc700
                else -> Palette.Zinc400
            },
        )
    }
}

/** Oxlar bir gün sürüşdürür; tarixə toxunanda təqvim açılır (istənilən gün, gələcək yox). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateStepper(label: String, day: String, tag: String, step: (Int) -> Unit, pick: (String) -> Unit, todayMillis: Long) {
    var calendar by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Zinc50),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.padding(start = 12.dp).width(96.dp), fontSize = 14.sp, color = Palette.Zinc500, fontWeight = FontWeight.SemiBold)
        Box(Modifier.testTag("${tag}_prev")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Bir gün əvvəl") { step(-1) } }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { calendar = true }.padding(vertical = 8.dp).testTag("${tag}_calendar"),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.DateRange, null, Modifier.size(18.dp), tint = Palette.Brand600)
            Text(Dates.shown(day), Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
        }
        Box(Modifier.testTag("${tag}_next")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Bir gün sonra") { step(1) } }
    }
    if (calendar) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = Dates.utcMillis(day),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { pick(Dates.fromUtcMillis(it)) }
                    calendar = false
                }) { Text("Seç", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { calendar = false }) { Text("Bağla") } },
        ) {
            DatePicker(state, title = { Text(label, Modifier.padding(start = 24.dp, top = 16.dp), fontWeight = FontWeight.Bold) })
        }
    }
}

@Composable
internal fun Badge(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
internal fun Stat(value: String, label: String, modifier: Modifier, color: Color = Palette.Ink, background: Color = Color.White) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(background).padding(10.dp)) {
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, fontSize = 12.sp, color = Palette.Zinc500, maxLines = 2)
    }
}

/** Məlumat hələ yoxdur: yüklənir və ya yüklənmədi. */
@Composable
internal fun Pending(busy: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(color = Palette.Brand500) else Text("Məlumat yüklənmədi.", color = Palette.Zinc500)
    }
}

@Composable
internal fun Empty(text: String) {
    Text(text, color = Palette.Zinc500, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
}

/** Serverin UTC vaxtı → telefonun yerli "27.11.2026 14:05". */
internal fun stamp(iso: String?): String = Dates.local(iso)?.let { (day, time) -> Dates.shown(day) + " " + time } ?: "—"
