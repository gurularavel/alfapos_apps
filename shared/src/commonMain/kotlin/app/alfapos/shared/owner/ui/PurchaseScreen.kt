package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.owner.DraftLine
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.owner.DraftStore
import app.alfapos.shared.owner.PendingSend
import app.alfapos.shared.owner.PurchaseApi
import app.alfapos.shared.owner.PurchaseDraft
import app.alfapos.shared.owner.PurchaseForm
import app.alfapos.shared.owner.PurchaseItem
import app.alfapos.shared.owner.PurchaseResult
import app.alfapos.shared.owner.parseDecimal
import app.alfapos.shared.owner.plainNumber
import app.alfapos.shared.owner.round2
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Chip
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PhoneIcon
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import app.alfapos.shared.ui.money
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manatla pul (serverin ondalık məbləği): 45.6 → "45.60 ₼". */
internal fun cash(value: Double): String = money((value * 100).roundToLong())

/**
 * Bazarlıq bölməsi: sahib bazarda aldıqlarını səbətə yazır, sonda "Yaz" ilə göndərir. Səbət telefonda saxlanır
 * ([DraftStore]), açar yazılana qədər dəyişmir: cavab gəlməsə təkrar göndəriş ikinci bazarlıq yaratmır.
 */
class PurchaseModel(private val owner: OwnerState) {
    /** Göndəriş ekranın deyil, modelin scope-undadır: tab dəyişəndə ləğv olunmur (cavab itsə də nəticə bilinməlidir). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val api = PurchaseApi(owner.api)
    private val drafts = DraftStore(owner.api.sessionStore)

    var form: PurchaseForm? by mutableStateOf(null)
        private set

    private var ownerId: Long = owner.owner?.id ?: 0

    var draft: PurchaseDraft by mutableStateOf(if (owner.owner != null) drafts.load(ownerId) else DraftStore.blank())
        private set

    /** Axtarış sahəsi. */
    var search: String by mutableStateOf("")

    /** Uğur mesajı ("Bazarlıq yazıldı: 45.60 ₼"); xətalar [OwnerState.error]-dadır. */
    var notice: String? by mutableStateOf(null)
        private set

    var submitting: Boolean by mutableStateOf(false)
        private set

    suspend fun load() {
        form = owner.guarded { api.form() } ?: return
    }

    /** Giriş edən sahibin səbəti: sessiya bitəndə yaddaşda qalır, eyni sahib yenidən girəndə qaytarılır, başqası görmür. */
    fun adopt(ownerId: Long) {
        this.ownerId = ownerId
        draft = drafts.load(ownerId)
    }

    /** Göndəriş gedəndə və nəticəsi bilinməyəndə səbət dəyişmir: yazılan şey ilə qalan şey fərqlənməsin. */
    val locked: Boolean get() = submitting || draft.pending

    fun add(line: DraftLine) {
        if (locked) return
        notice = null
        change(draft.copy(lines = draft.lines + line))
    }

    fun update(index: Int, quantity: Double, price: Double) {
        if (locked || index !in draft.lines.indices) return
        change(draft.copy(lines = draft.lines.mapIndexed { i, line -> if (i == index) line.copy(quantity = quantity, price = price) else line }))
    }

    fun remove(index: Int) {
        if (locked || index !in draft.lines.indices) return
        change(draft.copy(lines = draft.lines.filterIndexed { i, _ -> i != index }))
    }

    private fun change(next: PurchaseDraft) {
        draft = next
        drafts.save(next, ownerId)
    }

    /** Açıq vərəq (mal, dəyişmə, yeni mal, "Yaz"); sistem "Geri"si əvvəlcə onu bağlayır. */
    var picked: PurchaseItem? by mutableStateOf(null)
    var editing: Int? by mutableStateOf(null)
    var creating: Boolean by mutableStateOf(false)
    var saving: Boolean by mutableStateOf(false)

    /** "Səbəti boşalt" təsdiq vərəqi. */
    var discarding: Boolean by mutableStateOf(false)

    /** Açıq vərəq varsa bağlayır və true qaytarır. */
    fun closeSheet(): Boolean {
        val open = picked != null || editing != null || creating || saving || discarding
        picked = null
        editing = null
        creating = false
        saving = false
        discarding = false
        return open
    }

    /** UI üçün: göndəriş modelin scope-unda gedir. */
    fun send(accountId: Long?, supplierId: Long?, notes: String) {
        scope.launch { submit(accountId, supplierId, notes) }
    }

    /** "Yenidən göndər": eyni açar, eyni sətirlər, əvvəlki ödəniş seçimi. */
    fun resend() {
        val again = draft.sent ?: return
        send(again.accountId, again.supplierId, again.notes)
    }

    /** "Səbəti boşalt": səbət və açar silinir, yeni açar yaranır (əvvəlki göndəriş yazılıbsa Son bazarlıqlarda görünür). */
    fun discard() {
        if (submitting) return
        discarding = false
        notice = null
        draft = drafts.clear()
    }

    /**
     * Səbəti yazır: [accountId] ilə balansdan, yoxdursa nisyə ([supplierId]). Göndərişdən ƏVVƏL səbət "nəticəsi bilinmir"
     * kimi diskə yazılır. Dəqiq cavabda: uğurda səbət təmizlənir (yeni açarla), forma yenilənir; 4xx rədd cavabında
     * (409 istisna) səbət və açar qalır, redaktə yenidən açılır. Offline, vaxt bitməsi, 5xx, ləğv və sessiyanın
     * bitməsində səbət "nəticəsi bilinmir" qalır: yalnız eyni açarla təkrar göndərilə bilər. İkinci toxunuş gedişdə nəzərə alınmır.
     */
    suspend fun submit(accountId: Long?, supplierId: Long?, notes: String) {
        if (draft.lines.isEmpty() || submitting) return
        submitting = true
        notice = null
        change(draft.copy(sent = PendingSend(accountId, supplierId, notes)))
        val sending = draft
        var rejected = false
        try {
            val result = owner.guarded {
                try {
                    api.submit(sending, accountId, supplierId, notes)
                } catch (e: ApiError) {
                    // 409 (açar başqa tərkiblə işlənib) qeyri-müəyyəndir: səbət qalır, istifadəçi "Səbəti boşalt" edir
                    if (e.status in 400..499 && e.status != 409 && e.status != 408) rejected = true
                    throw e
                }
            }
            if (result == null) {
                if (rejected) change(draft.copy(sent = null))
                return
            }
            notice = when (result) {
                is PurchaseResult.Saved -> "Bazarlıq yazıldı: ${cash(result.total)}"
                PurchaseResult.Queued -> "Kassaya göndərildi — kassa açıq olanda yazılacaq"
            }
            draft = drafts.clear()
            load()
        } finally {
            submitting = false
        }
    }

    /**
     * Sessiya bitəndə / çıxışda: ekran vəziyyəti boşalır. Saxlanmış səbət toxunulmur (sessiya bitəndə itməməlidir);
     * onu yalnız açıq çıxış ([app.alfapos.shared.owner.OwnerAuth.logout]) silir.
     */
    fun reset() {
        form = null
        search = ""
        notice = null
        ownerId = 0
        closeSheet()
        draft = DraftStore.blank()
    }
}

@Composable
fun PurchaseScreen(state: OwnerState) {
    val model = state.purchase
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (model.form == null) model.load() }

    val form = model.form
    val lines = model.draft.lines
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PhoneHeader("Bazarlıq", "Bazarda aldıqlarınızı yazın") {
                PhoneIcon(Icons.Filled.Refresh, "Yenilə") { if (!state.busy) scope.launch { model.load() } }
            }
            model.notice?.let { Banner(it, error = false) }
            state.error?.let { Banner(it, error = true, onDismiss = state::dismissError) }
            if (form == null) {
                Pending(state.busy)
                return@Column
            }
            val query = model.search.trim().lowercase()
            val shown = if (query.isEmpty()) form.items else form.items.filter { it.name.lowercase().contains(query) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            model.search, { model.search = it.take(60) }, Modifier.weight(1f).testTag("purchase_search"),
                            placeholder = { Text("Mal axtar") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Palette.Zinc500) }, colors = fieldColors(),
                        )
                        SecondaryButton("Yeni mal", Modifier.testTag("purchase_new"), icon = Icons.Filled.Add, enabled = !model.locked) { if (!model.locked) model.creating = true }
                    }
                }
                if (lines.isNotEmpty()) {
                    item { SectionTitle("Səbət") }
                    itemsIndexed(lines) { index, line -> BasketCard(line, form, index, onEdit = { if (!model.locked) model.editing = index }, onRemove = { model.remove(index) }) }
                }
                item { SectionTitle("Mallar") }
                items(shown, key = { it.id }) { item -> ItemRow(item) { if (!model.locked) model.picked = item } }
                if (shown.isEmpty()) item { Empty(if (query.isEmpty()) "Mal siyahısı boşdur. \"Yeni mal\" ilə əlavə edin." else "Mal tapılmadı. \"Yeni mal\" ilə əlavə edin.") }
                if (lines.isEmpty() && form.recent.isNotEmpty()) {
                    item { SectionTitle("Son bazarlıqlar") }
                    items(form.recent, key = { "recent${it.id}" }) { r ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp).testTag("purchase_recent")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.lines.ifEmpty { "—" }, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cash(r.total), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Ink, maxLines = 1)
                            }
                            Text("${r.date} · ${r.paid}", fontSize = 13.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (lines.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.draft.pending) {
                        Text(
                            "Əvvəlki göndərmənin nəticəsi bilinmir. Eyni bazarlığı yenidən göndərin — iki dəfə yazılmayacaq.",
                            Modifier.testTag("purchase_pending_note"), fontSize = 14.sp, color = Palette.Red600,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Cəmi", fontSize = 13.sp, color = Palette.Zinc500)
                            Text(cash(model.draft.total), Modifier.testTag("purchase_total"), fontSize = 22.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
                        }
                        if (!model.draft.pending) {
                            PrimaryButton("Yaz", Modifier.testTag("purchase_save"), enabled = !model.submitting && !state.busy) { model.saving = true }
                        }
                    }
                    if (model.draft.pending) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Səbəti boşalt", Modifier.weight(1f).testTag("purchase_discard"), enabled = !model.submitting) { model.discarding = true }
                            PrimaryButton("Yenidən göndər", Modifier.weight(1f).testTag("purchase_resend"), enabled = !model.submitting && !state.busy) { model.resend() }
                        }
                    }
                }
            }
        }
        if (form != null) {
            model.picked?.let { item ->
                LineDialog(
                    title = item.name, unitLabel = item.unitLabel, quantity = null, price = item.price, confirm = "Əlavə et",
                    onDismiss = { model.picked = null },
                ) { q, p ->
                    model.picked = null
                    model.add(DraftLine(item.id, item.name, item.unit, q, p))
                }
            }
            model.editing?.let { index ->
                val line = lines.getOrNull(index)
                if (line == null) {
                    model.editing = null
                } else {
                    LineDialog(
                        title = line.name, unitLabel = form.units[line.unit] ?: line.unit, quantity = line.quantity, price = line.price,
                        confirm = "Yadda saxla", onDismiss = { model.editing = null },
                    ) { q, p ->
                        model.editing = null
                        model.update(index, q, p)
                    }
                }
            }
            if (model.creating) {
                NewItemDialog(form, onDismiss = { model.creating = false }) { line ->
                    model.creating = false
                    model.search = ""
                    model.add(line)
                }
            }
            if (model.saving) {
                SaveDialog(form, model.draft.total, onDismiss = { model.saving = false }) { accountId, supplierId, notes ->
                    model.saving = false
                    model.send(accountId, supplierId, notes)
                }
            }
            if (model.discarding) {
                Sheet("Səbət silinsin?", "Sil", true, "discard_confirm", onDismiss = { model.discarding = false }, onConfirm = { model.discard() }) {
                    Text("Səbət silinsin? Əvvəlki göndərmə yazılıbsa, Son bazarlıqlarda görünəcək.", fontSize = 16.sp, color = Palette.Ink)
                }
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
    focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
)

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Palette.Zinc500, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
}

@Composable
private fun ItemRow(item: PurchaseItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp).testTag("purchase_item"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.name, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            item.price?.let { "${cash(it)} / ${item.unitLabel}" } ?: item.unitLabel,
            fontSize = 14.sp, color = Palette.Zinc500, maxLines = 1,
        )
    }
}

@Composable
private fun BasketCard(line: DraftLine, form: PurchaseForm, index: Int, onEdit: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Brand50)
            .padding(start = 12.dp).testTag("basket_$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clickable(onClickLabel = "Dəyiş", onClick = onEdit).padding(vertical = 10.dp)) {
            Text(line.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${plainNumber(line.quantity)} ${form.units[line.unit] ?: line.unit} × ${cash(line.price)}",
                fontSize = 13.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(cash(line.total), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Ink, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
        Box(Modifier.testTag("basket_remove_$index")) { PhoneIcon(Icons.Filled.Delete, "Sil", Palette.Red600, onRemove) }
    }
}

@Composable
private fun NumberField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.take(12)) }, Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
    )
}

/**
 * Alt vərəq: ekranın üstündə (ayrıca pəncərə deyil) başlıq, sahələr və "Ləğv et" / təsdiq düymələri.
 * Kənara toxunmaq bağlayır.
 */
@Composable
private fun Sheet(
    title: String,
    confirm: String,
    enabled: Boolean,
    confirmTag: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val none = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color(0x80000000)).clickable(interactionSource = none, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color.White)
                .clickable(interactionSource = none, indication = null, onClick = {}).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Ləğv et", Modifier.weight(1f).testTag("sheet_cancel")) { onDismiss() }
                PrimaryButton(confirm, Modifier.weight(1f).testTag(confirmTag), enabled = enabled) { onConfirm() }
            }
        }
    }
}

/** Miqdar və qiymət (vergül də olur). [quantity] / [price] null-dursa sahə boş başlayır. Cəm aşağıda göstərilir. */
@Composable
private fun LineDialog(
    title: String,
    unitLabel: String,
    quantity: Double?,
    price: Double?,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
) {
    var qty by remember { mutableStateOf(quantity?.let { plainNumber(it) }.orEmpty()) }
    var cost by remember { mutableStateOf(price?.let { plainNumber(it) }.orEmpty()) }
    val q = parseDecimal(qty)?.takeIf { it > 0 }
    val p = parseDecimal(cost)?.takeIf { it >= 0 }
    Sheet(title, confirm, q != null && p != null, "line_confirm", onDismiss, { if (q != null && p != null) onConfirm(q, p) }) {
        NumberField("Miqdar ($unitLabel)", qty, "line_qty") { qty = it }
        NumberField("Qiymət (₼ / $unitLabel)", cost, "line_price") { cost = it }
        if (q != null && p != null) Text("Cəmi: ${cash(round2(q * p))}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
    }
}

/** Siyahıda olmayan mal: ad, vahid, miqdar, qiymət. Server onu mal siyahısına əlavə edir. */
@Composable
private fun NewItemDialog(form: PurchaseForm, onDismiss: () -> Unit, onConfirm: (DraftLine) -> Unit) {
    var name by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(if ("pc" in form.units) "pc" else form.units.keys.firstOrNull().orEmpty()) }
    var qty by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    val q = parseDecimal(qty)?.takeIf { it > 0 }
    val p = parseDecimal(cost)?.takeIf { it >= 0 }
    val ready = name.isNotBlank() && unit.isNotEmpty() && q != null && p != null
    Sheet("Yeni mal", "Əlavə et", ready, "new_confirm", onDismiss, { if (ready) onConfirm(DraftLine(null, name.trim(), unit, q!!, p!!)) }) {
        OutlinedTextField(
            name, { name = it.take(80) }, Modifier.fillMaxWidth().testTag("new_name"), label = { Text("Malın adı") }, singleLine = true,
            shape = RoundedCornerShape(12.dp), colors = fieldColors(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            form.units.forEach { (code, label) -> Chip(label, unit == code) { unit = code } }
        }
        NumberField("Miqdar", qty, "new_qty") { qty = it }
        NumberField("Qiymət (₼ / vahid)", cost, "new_price") { cost = it }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Text(
        text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Palette.Brand500 else Palette.Zinc100).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp).testTag(tag),
    )
}

/** "Yaz": hansı balansdan ödənildi (və ya nisyə + tədarükçü) və qeyd. */
@Composable
private fun SaveDialog(form: PurchaseForm, total: Double, onDismiss: () -> Unit, onConfirm: (Long?, Long?, String) -> Unit) {
    var accountId: Long? by remember { mutableStateOf(form.accounts.firstOrNull()?.id) }
    var credit by remember { mutableStateOf(form.accounts.isEmpty()) }
    var supplierId: Long? by remember { mutableStateOf(null) }
    var notes by remember { mutableStateOf("") }
    val ready = if (credit) supplierId != null else accountId != null
    Sheet(
        "Bazarlığı yaz · ${cash(total)}", "Yaz", ready, "pay_confirm", onDismiss,
        { if (ready) onConfirm(if (credit) null else accountId, if (credit) supplierId else null, notes) },
    ) {
        Text("Pul haradan çıxdı?", fontSize = 14.sp, color = Palette.Zinc500, fontWeight = FontWeight.SemiBold)
        form.accounts.forEach { a ->
            Choice("${a.name} · ${cash(a.balance)}", !credit && accountId == a.id, "pay_account_${a.id}") { credit = false; accountId = a.id }
        }
        Choice("Nisyə", credit, "pay_credit") { credit = true }
        if (credit) {
            Text("Tədarükçü", fontSize = 14.sp, color = Palette.Zinc500, fontWeight = FontWeight.SemiBold)
            if (form.suppliers.isEmpty()) Text("Tədarükçü yoxdur. Əvvəlcə saytda əlavə edin.", fontSize = 14.sp, color = Palette.Red600)
            form.suppliers.forEach { s -> Choice(s.name, supplierId == s.id, "pay_supplier_${s.id}") { supplierId = s.id } }
        }
        OutlinedTextField(
            notes, { notes = it.take(255) }, Modifier.fillMaxWidth().testTag("pay_notes"), label = { Text("Qeyd") },
            shape = RoundedCornerShape(12.dp), colors = fieldColors(),
        )
        if (form.toKassa) Text("Windows kassaya göndəriləcək", fontSize = 14.sp, color = Palette.Zinc500, modifier = Modifier.testTag("pay_to_kassa"))
    }
}
