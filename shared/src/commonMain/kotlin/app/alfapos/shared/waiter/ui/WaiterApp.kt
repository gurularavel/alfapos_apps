package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.Offline
import app.alfapos.shared.net.SessionExpired
import app.alfapos.shared.store.Connection
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.waiter.Staff
import app.alfapos.shared.waiter.WaiterAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Ofisiant tətbiqinin ekranları: qoşulma kodu, PIN, ana ekran. */
sealed interface WaiterScreen {
    data object Pair : WaiterScreen
    data object Pin : WaiterScreen
    data class Home(val staff: Staff) : WaiterScreen
}

/**
 * Ekranlar arası vəziyyət. Cihaz qoşulubsa `Pin`, yoxsa `Pair` ilə başlayır.
 * Şəbəkə sorğuları [guarded] ilə çağırılır: `SessionExpired` istifadəçini PIN ekranına qaytarır,
 * `ApiError` / `Offline` isə [error] kimi ekranda göstərilir.
 */
class WaiterState(
    private val auth: WaiterAuth,
    store: ConnectionStore,
    val deviceName: String = "Ofisiant telefonu",
    val appVersion: String = "1.0.0",
) {
    private val saved = store.load()

    var screen: WaiterScreen by mutableStateOf(if (saved != null) WaiterScreen.Pin else WaiterScreen.Pair)
        private set
    var shop: String by mutableStateOf(saved?.shop.orEmpty())
        private set
    var serverLabel: String by mutableStateOf(saved?.let(::label).orEmpty())
        private set
    var busy: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** Sorğunu icra edir; xətanı vəziyyətə çevirir və null qaytarır. Sonrakı ekranlar da bunu işlədir. */
    suspend fun <T> guarded(block: suspend () -> T): T? {
        busy = true
        error = null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            screen = WaiterScreen.Pin
            error = e.message
            null
        } catch (e: ApiError) {
            error = e.message
            null
        } catch (e: Offline) {
            error = e.message
            null
        } catch (e: Exception) {
            error = "Gözlənilməz xəta: ${e.message ?: e::class.simpleName}"
            null
        } finally {
            busy = false
        }
    }

    suspend fun pair(cloud: Boolean, address: String, code: String, name: String) {
        guarded {
            val connection = auth.pair(if (cloud) WaiterAuth.CLOUD_URL else address, code, name)
            shop = connection.shop
            serverLabel = label(connection)
            screen = WaiterScreen.Pin
        }
    }

    suspend fun login(pin: String) {
        guarded { screen = WaiterScreen.Home(auth.login(pin)) }
    }

    suspend fun logout() {
        guarded { auth.logout() }
        error = null
        screen = WaiterScreen.Pin
    }

    private fun label(connection: Connection) = if (connection.viaHub) "Windows kassa" else "alfapos.app"
}

private object Palette {
    val Brand50 = Color(0xFFF0F7EE)
    val Brand500 = Color(0xFF4F9A3F)
    val Brand600 = Color(0xFF3D7C30)
    val Brand700 = Color(0xFF326228)
    val Ink = Color(0xFF1F2A1D)
    val Zinc50 = Color(0xFFFAFAFA)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc500 = Color(0xFF71717A)
    val Red600 = Color(0xFFDC2626)
    val Pink300 = Color(0xFFFCA5A5)
    val Page = Color(0xFFF6F7F5)
}

@Composable
fun WaiterApp(state: WaiterState) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.Brand500,
            onPrimary = Color.White,
            secondary = Palette.Brand600,
            background = Palette.Page,
            surface = Color.White,
            onSurface = Palette.Ink,
            error = Palette.Red600,
        ),
    ) {
        when (val screen = state.screen) {
            WaiterScreen.Pair -> PairScreen(state)
            WaiterScreen.Pin -> PinScreen(state)
            is WaiterScreen.Home -> HomeScreen(state, screen.staff)
        }
    }
}

/** İlk açılış: telefon 6 rəqəmli kodla alfapos.app-a və ya Windows kassaya (şəbəkədə) qoşulur. */
@Composable
fun PairScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    var cloud by remember { mutableStateOf(true) }
    var address by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(state.deviceName) }

    Box(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("AlfaPOS Ofisiant", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Palette.Brand700)
            Text("Telefonu restoranın kassasına qoşun. Bu bir dəfə edilir.", color = Palette.Zinc500, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            ModeCard(
                Icons.Filled.Cloud, "alfapos.app (bulud)",
                "Restoranda Windows kassa yoxdur. Kod saytda: Ayarlar → Android kassalar.",
                cloud,
            ) { cloud = true }
            ModeCard(
                Icons.Filled.Computer, "Windows kassa (şəbəkə)",
                "Restoranda AlfaPOS Windows kassası var. Kod kassada: Ayarlar → Əlavə kassalar.",
                !cloud,
            ) { cloud = false }
            if (!cloud) {
                Field(address, { address = it }, "Windows kassanın ünvanı", "pair_address", placeholder = "192.168.1.10", keyboard = KeyboardType.Uri)
            }
            Field(code, { code = it.filter(Char::isDigit).take(6) }, "Qoşma kodu (6 rəqəm)", "pair_code", keyboard = KeyboardType.Number)
            Field(name, { name = it.take(60) }, "Bu telefonun adı", "pair_name", placeholder = "Məs. Ofisiant Nicat")
            state.error?.let {
                Text(it, color = Palette.Red600, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("pair_error"))
            }
            Button(
                onClick = { scope.launch { state.pair(cloud, address, code, name) } },
                enabled = !state.busy && code.length == 6,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand500),
            ) {
                Text(if (state.busy) "Qoşulur..." else "Qoşul", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, text: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) Palette.Brand50 else Color.White)
            .clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = if (active) Palette.Brand600 else Palette.Zinc400, modifier = Modifier.size(32.dp))
        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = if (active) Palette.Brand700 else Palette.Ink)
        Text(text, fontSize = 14.sp, color = Palette.Zinc500)
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        modifier = Modifier.fillMaxWidth().testTag(tag), singleLine = true,
        placeholder = placeholder?.let { { Text(it, color = Palette.Zinc400) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
            focusedContainerColor = Color.White, unfocusedContainerColor = Palette.Zinc50,
        ),
    )
}

/** Tünd fonda 4 rəqəmli PIN (kassanın kilid ekranı kimi). Xəta olanda nöqtələr sıfırlanır. */
@Composable
fun PinScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    LaunchedEffect(state.error, state.busy) { if (!state.busy) pin = "" }

    Box(Modifier.fillMaxSize().background(Palette.Ink).systemBarsPadding()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                state.shop.ifBlank { "AlfaPOS" }, fontSize = 26.sp, fontWeight = FontWeight.Black, color = Color.White,
                textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Text(
                state.deviceName + " · " + state.serverLabel, fontSize = 13.sp, color = Color.White.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(0.5f))
            Column(Modifier.widthIn(max = 380.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PIN kodunuzu daxil edin", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(4) { i ->
                        Box(Modifier.size(18.dp).clip(CircleShape).background(if (i < pin.length) Color.White else Color.White.copy(alpha = 0.2f)))
                    }
                }
                Text(
                    state.error ?: " ", color = Palette.Pink300, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 10.dp).height(48.dp),
                )
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "<").chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                        row.forEach { key ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1.35f).clip(RoundedCornerShape(18.dp))
                                    .background(if (key == "C" || key == "<") Color.Transparent else Color.White.copy(alpha = 0.1f))
                                    .clickable(enabled = !state.busy) {
                                        when (key) {
                                            "C" -> pin = ""
                                            "<" -> pin = pin.dropLast(1)
                                            else -> if (pin.length < 4) {
                                                pin += key
                                                if (pin.length == 4) scope.launch { state.login(pin) }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                when (key) {
                                    "<" -> Icon(Icons.AutoMirrored.Filled.Backspace, "Sil", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(30.dp))
                                    "C" -> Text("Təmizlə", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f))
                                    else -> Text(key, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("v${state.appVersion} · Kvadrat LLC", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.4f))
        }
    }
}

/** Boş ana ekran: növbəti tapşırıqlarda masalar və sifarişlər buraya gəlir. */
@Composable
fun HomeScreen(state: WaiterState, staff: Staff) {
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 24.dp)) {
            Text(state.shop.ifBlank { "AlfaPOS" }, fontSize = 14.sp, color = Palette.Zinc500)
            Text("Salam, ${staff.name}", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Palette.Brand700)
            Spacer(Modifier.weight(1f))
            Text(
                "Masalar və sifarişlər tezliklə burada olacaq.", color = Palette.Zinc500, fontSize = 16.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { scope.launch { state.logout() } },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Ink),
            ) { Text("Çıxış", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
