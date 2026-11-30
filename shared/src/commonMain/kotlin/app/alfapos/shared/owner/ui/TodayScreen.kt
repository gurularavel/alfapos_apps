package app.alfapos.shared.owner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.J
import app.alfapos.shared.update.AppUpdates
import app.alfapos.shared.nowMillis
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.money
import app.alfapos.shared.utcOffsetMinutes
import app.alfapos.shared.waiter.Dates
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

private val Sky500 = Color(0xFF0EA5E9)
private val Violet500 = Color(0xFF8B5CF6)
private val Teal500 = Color(0xFF14B8A6)
private val Rose400 = Color(0xFFFB7185)
private val Amber400 = Color(0xFFFBBF24)
private val Brand200 = Color(0xFFBBDFB0)
private val CATEGORY_COLORS = listOf(Palette.Brand500, Sky500, Amber400, Violet500, Rose400, Teal500)

/** Kassanın DashboardPage-dəki rəqəm formatları (BigDecimal-sız). */
internal object Fmt {
    fun pct(part: Double, total: Double): String = if (total == 0.0) "0%" else "${(part * 100 / total).roundToLong()}%"

    /** 12.5 → "▲ 12.5%", -3 → "▼ 3%". */
    fun change(value: Double): String = (if (value >= 0) "▲ " else "▼ ") + oneDecimal(abs(value)) + "%"

    fun oneDecimal(value: Double): String {
        val tenths = (value * 10).roundToLong()
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${abs(tenths % 10)}"
    }

    /** Miqdar: "400.0000" → "400", "2.50" → "2.5". */
    fun qty(value: J): String {
        val text = value.str?.trim() ?: return "—"
        return if (text.contains('.')) text.trimEnd('0').trimEnd('.').ifEmpty { "0" } else text
    }

    /** Pul "1250.5" → qəpik → "1250.50 ₼"; orta çek kimi hesablananlar üçün. */
    fun money(value: Double): String = app.alfapos.shared.ui.money((value * 100).roundToLong())

    fun two(value: Long): String = value.toString().padStart(2, '0')

    /** Telefonun yerli saatı (0–23). */
    fun hourNow(now: Long = nowMillis()): Long = (now + utcOffsetMinutes(now) * 60_000L).mod(86_400_000L) / 3_600_000L
}

private fun J.m(): String = money(cents)

/**
 * "Bu gün": kassanın Dashboard səhifəsi (`GET dashboard`), telefon üçün bir sütunda. Yalnız oxuyur:
 * kassadakı "Hesabat →" keçidləri və "hədəf qoy" düyməsi burada yoxdur.
 */
@Composable
fun TodayScreen(state: OwnerState) {
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    val owner = state.owner
    // Bölməyə hər girişdə və tətbiq önə qayıdanda yenilənir; köhnə rəqəmlər yüklənənə qədər görünür
    LaunchedEffect(state.todayReloads) { state.loadToday() }
    Column(Modifier.fillMaxSize()) {
        PhoneHeader("Bu gün", owner?.shop?.takeIf { it.isNotBlank() }) {
            Box(Modifier.testTag("today_refresh")) {
                PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { state.loadToday() } }
            }
            Box(Modifier.testTag("today_logout")) {
                PhoneIcon(Icons.AutoMirrored.Filled.Logout, "Çıxış") { confirmLogout = true }
            }
        }
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        val d = state.today
        if (d == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.busy) CircularProgressIndicator(color = Palette.Brand500) else Text("Məlumat yüklənmədi.", color = Palette.Zinc500)
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val hour = Fmt.hourNow()
                Column {
                    Text(
                        if (hour < 12) "Sabahınız xeyir" else if (hour < 18) "Günortanız xeyir" else "Axşamınız xeyir",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.Brand600,
                    )
                    Text("Xoş gəldiniz, ${owner?.name.orEmpty()} 👋", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
                    Text("Bu gün restoranınızda baş verənlər.", fontSize = 14.sp, color = Palette.Zinc500)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Kpi("Bugünkü gəlir", d["revenueToday"].m(), d["revenueChange"], Modifier.weight(1f), "kpi_revenue")
                    Kpi("Bugünkü sifarişlər", d["ordersToday"].long.toString(), d["ordersChange"], Modifier.weight(1f), "kpi_orders")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Kpi("Aktiv sifarişlər", d["activeOrders"].long.toString(), J.EMPTY, Modifier.weight(1f), "kpi_active")
                    Kpi("Servis haqqı / vergi", d["serviceToday"].m() + " / " + d["taxToday"].m(), J.EMPTY, Modifier.weight(1f), "kpi_service")
                }
                Block("Günlük satış hədəfi") { Goal(d["revenueToday"].double, d["goal"].double) }
                Block("Gəlir trendi", "son 7 gün") { Trend(d["trend"].items) }
                Block("Saatlar üzrə satış", "bu gün") { Hourly(d["hourly"].items) }
                Block("Kateqoriyalar üzrə satış", "bu gün") { Categories(d["categorySales"].items) }
                Returns(d["returnStats"])
                Block("Masalar üzrə satış", "bu gün") { Tables(d["tableSales"].items, d["tableStats"], d["branchCount"].long) }
                Block("Top məhsullar", "bu gün") { TopItems(d["topItems"].items) }
                Block("İşçilər üzrə satış", "bu gün") { Staff(d["staffSales"].items) }
                Block("Ödəniş növləri üzrə satış", "bu gün") { Payments(d["paymentMix"].items) }
                Block("Sifariş növləri üzrə satış", "bu gün") { OrderTypes(d["orderTypes"].items) }
                if (d["branchCount"].long > 1) Block("Filiallar üzrə satış", "bu gün") { Shares(d["branchSales"].items, "name", "branch_id", Sky500) }
                Block("Terminallar üzrə satış", "bu gün") { Shares(d["terminalSales"].items, "name", "terminal_id", Violet500) }
                Block("Az qalan stok") { LowStock(d["lowStock"].items) }
                Block("Bugünkü rezervlər") { Reservations(d["reservations"].items) }
                Block("Son rəylər") { Feedbacks(d["feedbacks"].items, d["cancelledToday"].long) }
                state.updates?.let { UpdateLine(it) }
            }
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Çıxış", fontWeight = FontWeight.Black) },
            text = { Text("Hesabdan çıxırsınız. Yenidən daxil olmaq üçün parol lazımdır.", fontSize = 16.sp) },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; scope.launch { state.logout() } }) {
                    Text("Çıx", color = Palette.Red600, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Ləğv et", fontSize = 16.sp) } },
            containerColor = Color.White,
        )
    }
}

/** Ən altda: "Versiya X · Yeniləməni yoxla" (toxunulan); yoxlama gedəndə "Yoxlanılır...". */
@Composable
private fun UpdateLine(updates: AppUpdates) {
    Text(
        if (updates.checking) "Versiya ${updates.version} · Yoxlanılır..." else "Versiya ${updates.version} · Yeniləməni yoxla",
        modifier = Modifier.fillMaxWidth().clickable(enabled = !updates.checking) { updates.checkNow() }.padding(vertical = 12.dp).testTag("update_check"),
        textAlign = TextAlign.Center, fontSize = 14.sp, color = Palette.Zinc500,
    )
}

/** Kart: başlıq və kiçik qeyd. */
@Composable
private fun Block(title: String, note: String? = null, border: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)
            .then(if (border != null) Modifier.border(2.dp, border, RoundedCornerShape(16.dp)) else Modifier)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = Palette.Ink, modifier = Modifier.weight(1f, fill = false))
            note?.let { Text(" $it", fontSize = 12.sp, color = Palette.Zinc500) }
        }
        content()
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Int = 6) {
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(Palette.Zinc100)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
    }
}

@Composable
private fun Stacked(parts: List<Pair<Float, Color>>, height: Int = 12) {
    val positive = parts.filter { it.first > 0 }
    if (positive.isEmpty()) return
    Row(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(Palette.Zinc100)) {
        positive.forEach { (share, color) -> Box(Modifier.weight(share).fillMaxHeight().background(color)) }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun Line(left: String, right: String, bold: Boolean = true, leftColor: Color = Palette.Ink, rightColor: Color = Palette.Ink, dot: Color? = null, note: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        dot?.let { Box(Modifier.size(10.dp).clip(CircleShape).background(it)); Spacer(Modifier.width(8.dp)) }
        Column(Modifier.weight(1f)) {
            Text(left, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = leftColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, fontSize = 12.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(8.dp))
        Text(right, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = rightColor, maxLines = 1)
    }
}

@Composable
private fun MiniStat(value: String, label: String, modifier: Modifier, background: Color = Palette.Zinc50, color: Color = Palette.Ink) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(background).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, fontSize = 11.sp, color = Palette.Zinc500, maxLines = 2)
    }
}

@Composable
private fun Muted(text: String) = Text(text, color = Palette.Zinc500, fontSize = 14.sp)

@Composable
private fun Kpi(label: String, value: String, change: J, modifier: Modifier, tag: String) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(14.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = if (value.length > 12) 16.sp else 22.sp, fontWeight = FontWeight.Black, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(tag))
        if (!change.isNull) {
            Text(Fmt.change(change.double), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (change.double >= 0) Palette.Brand600 else Palette.Red600)
            Text("dünənlə müqayisədə", fontSize = 11.sp, color = Palette.Zinc500, maxLines = 1)
        }
    }
}

@Composable
private fun Trend(days: List<J>) {
    val max = maxOf(days.maxOfOrNull { it["value"].double } ?: 1.0, 1.0)
    Row(Modifier.fillMaxWidth().height(170.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        days.forEachIndexed { i, day ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(day["value"].double.roundToLong().toString(), fontSize = 10.sp, color = Palette.Zinc500, maxLines = 1)
                val share = (day["value"].double / max).toFloat().coerceAtLeast(0.02f)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(share).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(if (i == days.lastIndex) Palette.Brand500 else Brand200),
                    )
                }
                Text(day["label"].str.orEmpty(), fontSize = 10.sp, color = Palette.Zinc500, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Goal(revenue: Double, goal: Double) {
    if (goal > 0) {
        val percent = (revenue * 100 / goal).roundToLong().toInt().coerceIn(0, 100)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(100.dp)) {
                    val stroke = 10.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(Palette.Zinc200, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                    if (percent > 0) drawArc(Palette.Brand500, -90f, 360f * percent / 100f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Text("$percent%", fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
            }
            Column {
                Text(Fmt.money(revenue), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Palette.Ink)
                Text("/ " + Fmt.money(goal), color = Palette.Zinc500)
            }
        }
    } else {
        Muted("Hədəf təyin edilməyib. Saytda Ayarlarda günlük hədəf qoya bilərsiniz.")
    }
}

/** Qrafikin sırasını açıb-bağlayan düymə: açıqda rəngli kvadrat, bağlıda boz və üstündən xətt. */
@Composable
private fun SeriesToggle(title: String, color: Color, on: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, if (on) color else Palette.Zinc200, RoundedCornerShape(50))
            .background(if (on) color.copy(alpha = 0.10f) else Color.White)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(if (on) color else Palette.Zinc200))
        Text(
            title, Modifier.padding(start = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (on) Palette.Ink else Palette.Zinc400,
            textDecoration = if (on) null else TextDecoration.LineThrough,
        )
    }
}

@Composable
private fun Hourly(hours: List<J>) {
    val peak = hours.maxByOrNull { it["total"].double }?.takeIf { it["total"].double > 0 }
    val now = Fmt.hourNow()
    val todaySum = hours.sumOf { it["total"].double }
    val lastWeek = hours.sumOf { it["last_week"].double }
    peak?.let { p ->
        val h = p["hour"].long
        Text("Pik saat: ${Fmt.two(h)}:00–${Fmt.two(h + 1)}:00 · ${p["total"].m()} · ${p["checks"].long} çek", fontSize = 14.sp, color = Palette.Zinc500)
    }
    if (lastWeek > 0) {
        val delta = (todaySum - lastWeek) * 100 / lastWeek
        Text(
            "Keçən həftə ilə: " + Fmt.change(delta), fontSize = 14.sp, fontWeight = FontWeight.Bold,
            color = if (delta >= 0) Palette.Brand600 else Palette.Red600,
        )
    }
    // Toxunanda o sıra qrafikdə gizlənir / görünür (ikisi birdən söndürülmür)
    var showToday by remember { mutableStateOf(true) }
    var showLastWeek by remember { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        SeriesToggle("bu gün", Palette.Brand500, showToday, "series_today") { if (!showToday || showLastWeek) showToday = !showToday }
        SeriesToggle("keçən həftə", Palette.Zinc400, showLastWeek, "series_last_week") { if (!showLastWeek || showToday) showLastWeek = !showLastWeek }
    }
    // Miqyas yalnız görünən sıralara görə: biri gizlənəndə o biri bütün hündürlüyü tutur
    val scale = maxOf(hours.maxOfOrNull { maxOf(if (showToday) it["total"].double else 0.0, if (showLastWeek) it["last_week"].double else 0.0) } ?: 1.0, 1.0)
    Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        hours.forEach { h ->
            val isPeak = peak != null && h["hour"].long == peak["hour"].long
            val current = h["hour"].long == now
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    val past = if (showLastWeek) (h["last_week"].double / scale).toFloat() else 0f
                    if (past > 0) Box(Modifier.fillMaxWidth().fillMaxHeight(past).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(Palette.Zinc200))
                    val share = if (showToday) (h["total"].double / scale).toFloat() else 0f
                    if (share > 0) {
                        Box(
                            Modifier.fillMaxWidth(0.7f).fillMaxHeight(share.coerceAtLeast(0.02f)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (isPeak) Palette.Brand600 else Palette.Brand500.copy(alpha = 0.8f))
                                .then(if (current) Modifier.border(2.dp, Amber400, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)) else Modifier),
                        )
                    }
                }
                Text(
                    Fmt.two(h["hour"].long), fontSize = 10.sp, maxLines = 1,
                    color = if (current) Palette.Amber700 else Palette.Zinc500, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
    if (hours.isEmpty()) Muted("Bu gün satış yoxdur.")
}

@Composable
private fun Categories(rows: List<J>) {
    val total = maxOf(rows.sumOf { it["amount"].double }, 1.0)
    val top = rows.take(6)
    val rest = rows.drop(6)
    val restSum = rest.sumOf { it["amount"].double }
    if (rows.isNotEmpty()) Stacked(top.mapIndexed { i, r -> r["amount"].double.toFloat() to CATEGORY_COLORS[i] } + listOf(restSum.toFloat() to Palette.Zinc200))
    top.forEachIndexed { i, r ->
        Line(r["title"].str.orEmpty(), r["amount"].m(), dot = CATEGORY_COLORS[i], note = Fmt.qty(r["qty"]) + " əd · " + Fmt.pct(r["amount"].double, total))
    }
    if (rest.isNotEmpty()) Line("Digər (${rest.size})", Fmt.money(restSum), dot = Palette.Zinc200, leftColor = Palette.Zinc500)
    if (rows.isEmpty()) Muted("Bu gün satış yoxdur.")
}

@Composable
private fun Returns(stats: J) {
    val afterBill = stats["after_bill"].long
    Block("Ləğv və qaytarma", "bu gün", border = if (afterBill > 0) Palette.Pink300 else null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            MiniStat(stats["count"].long.toString(), "məhsul", Modifier.weight(1f))
            MiniStat(stats["amount"].m(), "məbləğ", Modifier.weight(1f))
            MiniStat(stats["refunds"].m(), "pul qaytarılıb", Modifier.weight(1f), Palette.Red50, Palette.Red600)
        }
        if (afterBill > 0) {
            Text(
                "⚠ $afterBill məhsul hesab çeki verildikdən sonra silinib — yoxlayın.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Red600,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Red50).padding(10.dp),
            )
        }
        stats["by_staff"].items.forEach { Line(it["name"].str.orEmpty(), it["amount"].m(), note = "${it["count"].long} məhsul") }
        if (stats["by_staff"].items.isEmpty()) Muted("Bu gün ləğv və qaytarma yoxdur.")
    }
}

@Composable
private fun Tables(rows: List<J>, stats: J, branchCount: Long) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        MiniStat("${stats["used"].long}/${stats["tables"].long}", "satış olan masa", Modifier.weight(1f))
        MiniStat(stats["occupied"].long.toString(), "hazırda dolu", Modifier.weight(1f), Palette.Amber50, Palette.Amber700)
        val checks = stats["checks"].long
        MiniStat(if (checks > 0) Fmt.money(stats["total"].double / checks) else "—", "orta masa çeki", Modifier.weight(1f))
    }
    val max = maxOf(rows.maxOfOrNull { it["total"].double } ?: 1.0, 1.0)
    rows.forEach { r ->
        val title = r["title"].str.orEmpty() +
            (if (branchCount > 1 && !r["branch"].isNull) " · " + r["branch"].str else "") +
            (if (!r["open_total"].isNull) "  (dolu)" else "")
        Line(title, r["total"].m(), note = "${r["checks"].long} çek")
        Bar((r["total"].double / max).toFloat(), Teal500)
    }
    if (rows.isEmpty()) Muted("Bu gün masalardan satış yoxdur.")
}

@Composable
private fun TopItems(rows: List<J>) {
    rows.forEachIndexed { i, r ->
        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(Palette.Brand50), contentAlignment = Alignment.Center) {
                Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Palette.Brand700)
            }
            Spacer(Modifier.width(8.dp))
            Text(r["title"].str.orEmpty(), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Fmt.qty(r["qty"]) + " əd.", color = Palette.Zinc500)
        }
    }
    if (rows.isEmpty()) Muted("Bu gün satış yoxdur.")
}

@Composable
private fun Staff(rows: List<J>) {
    val max = maxOf(rows.maxOfOrNull { maxOf(it["orders_total"].double, it["collected"].double) } ?: 1.0, 1.0)
    rows.forEach { r ->
        Line(r["name"].str.orEmpty() + "  " + r["role"].str.orEmpty(), money(maxOf(r["orders_total"].cents, r["collected"].cents)))
        if (r["orders"].long > 0) Bar((r["orders_total"].double / max).toFloat(), Amber400)
        if (r["checks"].long > 0) {
            Spacer(Modifier.height(3.dp))
            Bar((r["collected"].double / max).toFloat(), Palette.Brand500)
        }
        Text(
            listOfNotNull(
                if (r["orders"].long > 0) "● ${r["orders"].long} sifariş · ${r["orders_total"].m()}" else null,
                if (r["checks"].long > 0) "● kassa: ${r["checks"].long} çek · ${r["collected"].m()}" else null,
            ).joinToString("   "),
            fontSize = 12.sp, color = Palette.Zinc500, modifier = Modifier.padding(bottom = 8.dp),
        )
    }
    if (rows.isEmpty()) {
        Muted("Bu gün satış yoxdur.")
    } else {
        Text("● sarı — qəbul etdiyi sifarişlər   ● yaşıl — kassaya yığdığı çeklər", fontSize = 12.sp, color = Palette.Zinc400)
    }
}

@Composable
private fun Shares(rows: List<J>, name: String, idKey: String, color: Color) {
    val total = maxOf(rows.sumOf { it["total"].double }, 1.0)
    rows.forEach { r ->
        Line(
            r[name].str.orEmpty(), r["total"].m(), leftColor = if (r[idKey].isNull) Palette.Zinc500 else Palette.Ink,
            note = "${r["checks"].long} çek · " + Fmt.pct(r["total"].double, total),
        )
        Bar((r["total"].double / total).toFloat(), if (r[idKey].isNull) Palette.Zinc200 else color, 8)
    }
    if (rows.isEmpty()) Muted("Bu gün satış yoxdur.")
}

private fun typeColor(type: String?) = when (type) {
    "dinein" -> Palette.Brand500
    "takeaway" -> Amber400
    "delivery" -> Sky500
    else -> Palette.Zinc400
}

@Composable
private fun OrderTypes(rows: List<J>) {
    val total = maxOf(rows.sumOf { it["total"].double }, 1.0)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        rows.forEach { r ->
            Column(
                Modifier.weight(1f).border(1.dp, Palette.Zinc100, RoundedCornerShape(12.dp)).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(typeColor(r["type"].str)))
                Text(r["label"].str.orEmpty(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Zinc500, maxLines = 1)
                Text(r["total"].m(), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Ink, maxLines = 1)
                Text(Fmt.pct(r["total"].double, total), fontSize = 11.sp, color = Palette.Zinc500)
            }
        }
    }
    Stacked(rows.map { it["total"].double.toFloat() to typeColor(it["type"].str) }, 10)
    rows.forEach { r ->
        val checks = r["checks"].long
        val avg = if (checks > 0) Fmt.money(r["total"].double / checks) else "—"
        val open = r["open"].long
        Line(
            r["label"].str.orEmpty(), "açıq $open", bold = open > 0, rightColor = if (open > 0) Palette.Amber700 else Palette.Zinc400,
            note = "$checks çek · orta $avg",
        )
    }
    if (rows.isEmpty()) Muted("Bu gün satış yoxdur.")
}

private fun payColor(icon: String?) = when (icon) {
    "cash" -> Palette.Brand500
    "card" -> Sky500
    "online" -> Violet500
    "other" -> Amber400
    else -> Palette.Zinc400
}

@Composable
private fun Payments(rows: List<J>) {
    val total = maxOf(rows.sumOf { it["total"].double }, 1.0)
    if (rows.isNotEmpty()) Stacked(rows.map { it["total"].double.toFloat() to payColor(it["icon"].str) })
    rows.forEach { r ->
        val avg = Fmt.money(r["total"].double / maxOf(1L, r["checks"].long))
        Line(
            r["title"].str.orEmpty(), r["total"].m() + if (r["change"].isNull) "" else "  " + Fmt.change(r["change"].double),
            dot = payColor(r["icon"].str), note = "${r["checks"].long} çek · orta $avg · " + Fmt.pct(r["total"].double, total),
        )
    }
    if (rows.isEmpty()) Muted("Bu gün ödəniş yoxdur.")
}

@Composable
private fun LowStock(rows: List<J>) {
    rows.forEach {
        Line(
            it["title"].str.orEmpty(), Fmt.qty(it["quantity"]) + " " + it["unit"].str.orEmpty(),
            rightColor = if (it["quantity"].double <= 0) Palette.Red600 else Palette.Amber700,
        )
    }
    if (rows.isEmpty()) Muted("Hər şey qaydasındadır.")
}

@Composable
private fun Reservations(rows: List<J>) {
    rows.forEach {
        val time = Dates.local(it["reserved_at"].str)?.second ?: "—"
        Line(it["customer_name"].str.orEmpty() + " · ${it["people"].long} nəfər", time)
    }
    if (rows.isEmpty()) Muted("Rezerv yoxdur.")
}

@Composable
private fun Feedbacks(rows: List<J>, cancelled: Long) {
    rows.forEach { f ->
        Column(Modifier.padding(vertical = 5.dp)) {
            Text(
                (f["name"].str?.takeIf { it.isNotBlank() } ?: "Anonim") + " " + "★".repeat(f["rating"].long.toInt().coerceIn(0, 5)),
                fontWeight = FontWeight.SemiBold, color = Palette.Ink,
            )
            f["comment"].str?.let { Text(it, color = Palette.Zinc500, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
    if (rows.isEmpty()) Muted("Hələ rəy yoxdur.")
    Text("Ləğv edilmiş sifarişlər (bu gün): $cancelled", fontSize = 12.sp, color = Palette.Zinc500, modifier = Modifier.padding(top = 8.dp))
}
