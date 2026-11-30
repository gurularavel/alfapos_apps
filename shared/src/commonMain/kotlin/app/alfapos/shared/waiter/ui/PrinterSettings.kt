package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import app.alfapos.shared.print.PrinterScan
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton

/**
 * Printerlər (kassanın Ayarlar → Printerlər kartı): qəbz printeri, defolt mətbəx printeri və kassada çap olunan
 * hər şöbənin öz printeri. Hər sətirdə "Sınaq" çapı. Ünvanlar telefonda qalır (admin PIN-i istənmir).
 */
@Composable
fun PrinterSettingsScreen(state: WaiterState) {
    val printers = state.printers
    val settings = state.printSettings
    var receipt by remember { mutableStateOf(printers.receipt) }
    var kitchen by remember { mutableStateOf(printers.ownKitchen(null)) }
    var searching by remember { mutableStateOf(false) }
    val own = remember { mutableStateMapOf<Long, String>().apply { settings.departments.forEach { put(it.id, printers.ownKitchen(it.id)) } } }

    if (searching) {
        PrinterSearchDialog(state, onClose = { searching = false }) { address, kitchenPrinter ->
            if (kitchenPrinter) {
                kitchen = address
                printers.setKitchen(null, address)
            } else {
                receipt = address
                printers.receipt = address
            }
            state.printerPicked(if (kitchenPrinter) "Mətbəx printeri: $address" else "Qəbz printeri: $address")
        }
    }

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Printerlər", "Wi‑Fi / kabel, port 9100", onBack = { state.back() })
        state.notice?.let { Banner(it, error = false) }
        state.printError?.let { Banner(it, error = true, tag = "print_error") { state.dismissPrintError() } }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Printerin IP ünvanını yazın (printerin özündən sınaq çapında görünür) və ya \"Printer axtar\" ilə şəbəkədə tapın. Kağız eni saytdakı Çap ayarlarından gəlir: ${settings.paperWidth} mm.",
                color = Palette.Zinc500, fontSize = 15.sp,
            )
            SecondaryButton("Printer axtar", Modifier.fillMaxWidth().testTag("printer_search"), icon = Icons.Filled.Search) { searching = true }
            PrinterRow(receipt, { receipt = it }, "Qəbz printeri", "printer_receipt", "192.168.1.50") {
                printers.receipt = receipt
                state.testPrint(printers.receipt)
            }
            PrinterRow(kitchen, { kitchen = it }, "Mətbəx printeri (boş = qəbz printeri)", "printer_kitchen", "192.168.1.51") {
                printers.setKitchen(null, kitchen)
                state.testPrint(printers.kitchen(null))
            }
            settings.departments.forEach { department ->
                PrinterRow(own[department.id].orEmpty(), { own[department.id] = it }, "${department.name} printeri (boş = mətbəx printeri)", "printer_department_${department.id}") {
                    printers.setKitchen(department.id, own[department.id].orEmpty())
                    state.testPrint(printers.kitchen(department.id))
                }
            }
            Text(
                if (settings.autoPrintKot) "Sifariş mətbəxə gedəndə şöbələrin çeki bu printerlərdə çap olunur. Printer yazılmayıbsa telefon çap etmir."
                else "Saytda avtomatik mətbəx çeki söndürülüb (Çap ayarları): telefon yalnız hesab və köçürmə çekini çap edir.",
                color = Palette.Zinc500, fontSize = 14.sp,
            )
            PrimaryButton("Saxla", Modifier.fillMaxWidth()) {
                printers.receipt = receipt
                printers.setKitchen(null, kitchen)
                own.forEach { (id, address) -> printers.setKitchen(id, address) }
                state.printersSaved()
            }
        }
    }
}

@Composable
private fun PrinterRow(value: String, onChange: (String) -> Unit, label: String, tag: String, placeholder: String? = null, onTest: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value, onValueChange = { onChange(it.trim().take(64)) }, label = { Text(label) },
            modifier = Modifier.weight(1f).testTag(tag), singleLine = true,
            placeholder = placeholder?.let { { Text(it, color = Palette.Zinc400) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
                focusedContainerColor = Color.White, unfocusedContainerColor = Palette.Zinc50,
            ),
        )
        SecondaryButton("Sınaq", onClick = onTest)
    }
}

/**
 * Şəbəkədə printer axtarışı (kassanın PrinterSearchDialog-u): telefonun şəbəkəsində 9100 portu açıq olan ünvanlar.
 * Hər birinə sınaq çapı göndərib qəbz və ya mətbəx printeri kimi seçmək olur.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrinterSearchDialog(state: WaiterState, onClose: () -> Unit, onPick: (address: String, kitchen: Boolean) -> Unit) {
    val local = remember { state.network.localAddress() }
    val hosts = remember(local) { local?.let { PrinterScan.hostsToScan(it.first, it.second) }.orEmpty() }
    var checked by remember { mutableStateOf(0) }
    var found by remember { mutableStateOf<List<String>?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        if (hosts.isEmpty()) {
            found = emptyList()
            return@LaunchedEffect
        }
        found = null
        checked = 0
        val progress = MutableStateFlow(0)
        val watcher = launch { progress.collect { checked = it } }
        found = PrinterScan.scan(hosts, probe = { state.network.isOpen(it) }, onProgress = { progress.value = it })
        watcher.cancel()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Şəbəkədə printer axtarışı", fontWeight = FontWeight.Black) },
        text = {
            val result = found
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    local == null -> Text("Telefon Wi‑Fi və ya kabel şəbəkəsinə qoşulmayıb.", color = Palette.Red600, fontWeight = FontWeight.Bold)
                    result == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = Palette.Brand500)
                        Text("Axtarılır: $checked / ${hosts.size} ünvan (${local.first})", fontWeight = FontWeight.SemiBold)
                    }
                    result.isEmpty() -> Text(
                        "Printer tapılmadı. Printerin yandığını və telefonla eyni Wi‑Fi / şəbəkədə olduğunu yoxlayın. Printer ünvanını öz sınaq çapında da göstərir: onu əl ilə yazmaq olar.",
                        color = Palette.Zinc700,
                    )
                    else -> {
                        Text("${result.size} printer tapıldı (9100 portu açıqdır). Sınaq çapı gələni seçin.", color = Palette.Zinc500)
                        result.forEach { address ->
                            FlowRow(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Zinc50).padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                            ) {
                                Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Filled.Print, null, tint = Palette.Brand600)
                                    Text(address, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                }
                                SecondaryButton("Sınaq", Modifier.testTag("pick_test_$address")) { state.testPrint(address) }
                                SecondaryButton("Qəbz", Modifier.testTag("pick_receipt_$address")) { onPick(address, false) }
                                PrimaryButton("Mətbəx", Modifier.testTag("pick_kitchen_$address")) { onPick(address, true) }
                            }
                        }
                        Text("Printerin ünvanı sonra dəyişməsin deyə routerdə ona sabit IP verin.", fontSize = 13.sp, color = Palette.Zinc500)
                    }
                }
            }
        },
        confirmButton = {
            if (found != null && hosts.isNotEmpty()) TextButton(onClick = { round++ }) { Text("Yenidən axtar", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Bağla", fontSize = 16.sp) } },
        containerColor = Color.White,
    )
}
