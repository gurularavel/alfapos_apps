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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
 * Dövr: Bu gün / Dünən / Bu həftə / Bu ay və ya iki addımlayıcı ilə öz tarixi (tarix seçicisi yoxdur).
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

    fun reset() {
        period = Period.Today
        from = today()
        to = from
    }

    /** "01.11.2026 — 27.11.2026" və ya bir gün. */
    val label: String get() = if (from == to) Dates.shown(from) else Dates.shown(from) + " — " + Dates.shown(to)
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
            Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DateStepper("Başlanğıc", model.from, "from", model::stepFrom)
                DateStepper("Son", model.to, "to", model::stepTo)
            }
        }
    }
}

@Composable
private fun DateStepper(label: String, day: String, tag: String, step: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Zinc50),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.padding(start = 12.dp).width(96.dp), fontSize = 14.sp, color = Palette.Zinc500, fontWeight = FontWeight.SemiBold)
        Box(Modifier.testTag("${tag}_prev")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Bir gün əvvəl") { step(-1) } }
        Text(Dates.shown(day), Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
        Box(Modifier.testTag("${tag}_next")) { PhoneIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Bir gün sonra") { step(1) } }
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
