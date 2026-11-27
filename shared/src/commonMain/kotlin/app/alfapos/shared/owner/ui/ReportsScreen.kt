package app.alfapos.shared.owner.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.owner.ReportLink
import app.alfapos.shared.owner.ReportTable
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import kotlinx.coroutines.launch

/** Hesabatlar bölməsi: siyahı → açılmış hesabatın cədvəli (dövr və filial ilə). */
class ReportsModel(private val owner: OwnerState) {
    var links: List<ReportLink>? by mutableStateOf(null)
        private set
    var open: ReportLink? by mutableStateOf(null)
        private set
    var table: ReportTable? by mutableStateOf(null)
        private set
    var branchId: Long? by mutableStateOf(null)
        private set
    val period = PeriodModel()

    /** Siyahıdakı axtarış və sürüşmə yeri: hesabatdan qayıdanda yerində qalır. */
    var search: String by mutableStateOf("")
    val listState = LazyListState()

    suspend fun load() {
        owner.guarded { owner.data.reports() }?.let { links = it }
    }

    fun select(link: ReportLink) {
        if (open?.slug != link.slug) table = null
        open = link
    }

    fun chooseBranch(id: Long?) {
        branchId = id
    }

    /** Açılmış hesabatı seçilmiş dövr və filial üçün yükləyir. */
    suspend fun loadTable() {
        val link = open ?: return
        val result = owner.guarded { owner.data.report(link.slug, period.from, period.to, branchId) } ?: return
        if (open?.slug == link.slug) table = result
    }

    /** Hesabatdan siyahıya qayıdır; açıq hesabat yoxdursa false. */
    fun close(): Boolean {
        if (open == null) return false
        open = null
        table = null
        return true
    }

    fun reset() {
        links = null
        open = null
        table = null
        branchId = null
        search = ""
        period.reset()
    }
}

@Composable
fun ReportsScreen(state: OwnerState) {
    if (state.reports.open != null) ReportScreen(state) else ReportList(state)
}

/** Hesabatlar siyahısı (kassanın ReportsPage-i): qruplar, axtarış. */
@Composable
private fun ReportList(state: OwnerState) {
    val model = state.reports
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (model.links == null) model.load() }
    Column(Modifier.fillMaxSize()) {
        val links = model.links
        PhoneHeader("Hesabatlar", links?.let { "${it.size} hesabat" }) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.load() } }
        }
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        if (links == null) {
            Pending(state.busy)
            return@Column
        }
        val q = model.search.trim().lowercase()
        val shown = links.filter { q.isEmpty() || (it.title + " " + it.description).lowercase().contains(q) }
        LazyColumn(Modifier.fillMaxSize(), state = model.listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(
                    model.search, { model.search = it.take(60) }, Modifier.fillMaxWidth().testTag("reports_search"),
                    placeholder = { Text("Hesabat axtar") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
                        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                    ),
                )
            }
            shown.groupBy { it.group }.forEach { (group, reports) ->
                item(key = "group-$group") {
                    Text(group, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Zinc700, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                }
                items(reports, key = { it.slug }) { link ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White)
                            .clickable { model.select(link) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(link.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
                        if (link.description.isNotBlank()) {
                            Text(link.description, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (shown.isEmpty()) item { Empty("Hesabat tapılmadı.") }
        }
    }
}

/** Açılmış hesabat (kassanın ReportPage-i): dövr, filial, telefonda üfüqi sürüşən cədvəl, altda cəm sətri. Çap yoxdur. */
@Composable
private fun ReportScreen(state: OwnerState) {
    val model = state.reports
    val link = model.open ?: return
    val period = model.period
    val scope = rememberCoroutineScope()
    // Hesabat açılanda "Bu gün" kimi hazır aralıq bu günə görə yenilənir (gecə yarısından sonra köhnəlməsin)
    LaunchedEffect(Unit) { period.refresh() }
    LaunchedEffect(link.slug, period.from, period.to, model.branchId) { model.loadTable() }
    Column(Modifier.fillMaxSize()) {
        PhoneHeader(link.title, link.group, onBack = { model.close() }) {
            PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.loadTable() } }
        }
        PeriodPicker(period)
        val table = model.table
        val branches = table?.branches.orEmpty()
        if (branches.size > 1) {
            Row(
                Modifier.fillMaxWidth().background(Color.White).horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip("Bütün filiallar", model.branchId == null) { model.chooseBranch(null) }
                branches.forEach { b -> Chip(b.name, model.branchId == b.id) { model.chooseBranch(b.id) } }
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Palette.Brand500) else Box(Modifier.height(2.dp))
        state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
        if (table == null) {
            Pending(state.busy)
            return@Column
        }
        Text(
            "Dövr: " + period.label + if (table.description.isNotBlank()) " · " + table.description else "",
            fontSize = 13.sp, color = Palette.Zinc500, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
        ReportGrid(table, Modifier.weight(1f).padding(horizontal = 8.dp).padding(bottom = 8.dp))
    }
}

private val FIRST_COLUMN = 128.dp

/** Sütunun eni ən uzun xanaya görə (ilk 200 sətir), 64–220dp. */
private fun widths(table: ReportTable): List<Dp> = (1 until table.columns.size).map { c ->
    val cells = sequenceOf(table.columns[c]) + table.rows.asSequence().take(200).map { it.getOrNull(c).orEmpty() } + sequenceOf(table.total?.getOrNull(c).orEmpty())
    val chars = cells.maxOf { it.length }
    (chars * 8 + 24).coerceIn(64, 220).dp
}

@Composable
private fun ReportGrid(table: ReportTable, modifier: Modifier) {
    // Bir ScrollState bütün sətirlərdə: başlıq, sətirlər və cəm birlikdə sürüşür, birinci sütun yerində qalır
    val scroll = rememberScrollState()
    val widths = remember(table) { widths(table) }
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).border(1.dp, Palette.Zinc100, RoundedCornerShape(14.dp))) {
        GridRow(table.columns, widths, scroll, Palette.Zinc100, FontWeight.Bold, Palette.Zinc700, 13)
        if (table.rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { Empty("Bu dövr üçün məlumat yoxdur") }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(table.rows) { row ->
                    GridRow(row, widths, scroll, Color.White, FontWeight.Normal, Palette.Ink, 14)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Zinc100))
                }
            }
        }
        if (table.total != null && table.rows.isNotEmpty()) {
            Box(Modifier.testTag("report_total")) {
                GridRow(table.total, widths, scroll, Palette.Brand50, FontWeight.Black, Palette.Ink, 14)
            }
        }
    }
}

@Composable
private fun GridRow(cells: List<String>, widths: List<Dp>, scroll: ScrollState, background: Color, weight: FontWeight, color: Color, size: Int) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(background), verticalAlignment = Alignment.CenterVertically) {
        Text(
            cells.firstOrNull().orEmpty(), fontSize = size.sp, fontWeight = if (weight == FontWeight.Normal) FontWeight.SemiBold else weight, color = color,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(FIRST_COLUMN).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Zinc200))
        Row(Modifier.weight(1f).horizontalScroll(scroll)) {
            widths.forEachIndexed { i, width ->
                Text(
                    cells.getOrNull(i + 1).orEmpty(), fontSize = size.sp, fontWeight = weight, color = color, maxLines = 1, textAlign = TextAlign.End,
                    modifier = Modifier.width(width).padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
    }
}
