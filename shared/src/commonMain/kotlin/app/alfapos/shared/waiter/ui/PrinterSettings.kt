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
    val own = remember { mutableStateMapOf<Long, String>().apply { settings.departments.forEach { put(it.id, printers.ownKitchen(it.id)) } } }

    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Printerlər", "Wi‑Fi / kabel, port 9100", onBack = { state.back() })
        state.notice?.let { Banner(it, error = false) }
        state.printError?.let { Banner(it, error = true, tag = "print_error") { state.dismissPrintError() } }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Printerin IP ünvanını yazın (printerin özündən sınaq çapında görünür). Kağız eni saytdakı Çap ayarlarından gəlir: ${settings.paperWidth} mm.",
                color = Palette.Zinc500, fontSize = 15.sp,
            )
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
