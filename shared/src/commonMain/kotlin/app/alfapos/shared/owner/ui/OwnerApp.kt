package app.alfapos.shared.owner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import app.alfapos.shared.net.Offline
import app.alfapos.shared.update.AppUpdates
import app.alfapos.shared.net.SessionExpired
import app.alfapos.shared.owner.Owner
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.OwnerData
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PrimaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Sahib tətbiqinin ekranları: e-poçt/parol girişi və alt naviqasiyalı əsas hissə. */
sealed interface OwnerScreen {
    data object Login : OwnerScreen
    data object Main : OwnerScreen
}

/** Alt naviqasiyanın bölmələri. */
enum class OwnerTab(val title: String, val scopes: String) {
    Today("Bu gün", "DASHBOARD"),
    Reports("Hesabatlar", "REPORTS"),
    Stock("Anbar", "INVENTORY"),
    Purchase("Bazarlıq", "EXPENSES"),
    Returns("Ləğvlər", "APPROVE,REPORTS"),
    Invoices("Fakturalar", "INVOICES"),
}

/**
 * Ekranlar arası vəziyyət. Tətbiq əsasən oxuyur (yeganə yazı: "Bazarlıq").
 * Sorğular [guarded] ilə gedir: `SessionExpired` giriş ekranına qaytarır (e-poçt yerində qalır, saxlanmış sessiya
 * silinir), `ApiError` / `Offline` [error] kimi göstərilir. Saxlanmış sessiya varsa tətbiq birbaşa əsas hissədə açılır.
 */
class OwnerState(private val auth: OwnerAuth, val appVersion: String = "1.0.0") {
    /** Yeniləmə vəziyyəti (MainActivity doldurur, testlərdə null: "Bu gün"də "Yeniləməni yoxla" görünmür). */
    var updates: AppUpdates? by mutableStateOf(null)

    private val restored: Owner? = auth.restore()

    var screen: OwnerScreen by mutableStateOf(if (restored != null) OwnerScreen.Main else OwnerScreen.Login)
        private set
    var tab: OwnerTab by mutableStateOf(OwnerTab.entries.firstOrNull { restored?.allows(it.scopes) == true } ?: OwnerTab.Today)
        private set
    var owner: Owner? by mutableStateOf(restored)
        private set

    /** Bu istifadəçinin görə bildiyi bölmələr (menecerdə serverin icazələrinə görə). */
    val tabs: List<OwnerTab> get() = OwnerTab.entries.filter { owner?.allows(it.scopes) == true }

    /** "Bu gün" ekranı bu dəyər dəyişəndə yenidən yüklənir (tətbiq önə qayıdanda). */
    var todayReloads: Int by mutableStateOf(0)
        private set

    /** Giriş formasındakı e-poçt: son uğurlu girişdən. */
    var email: String by mutableStateOf(auth.savedEmail().orEmpty())

    private var running: Int by mutableStateOf(0)
    val busy: Boolean get() = running > 0
    var error: String? by mutableStateOf(null)
        private set

    /** Giriş etmiş sessiyanın klienti (yeniləmə yoxlaması restoranı ondan tanıyır). */
    val api: ApiClient get() = auth.api

    /** Kassanın Dashboard səhifəsinin məlumatı (`GET dashboard` → data); yüklənməyibsə null. */
    var today: J? by mutableStateOf(null)
        private set

    /** Hesabatlar, anbar, ləğvlər və fakturalar: yalnız GET (OwnerData). */
    val data = OwnerData(auth.api)
    val reports = ReportsModel(this)
    val stock = StockModel(this)
    val purchase = PurchaseModel(this)
    val returns = ReturnsModel(this)
    val invoices = InvoicesModel(this)

    suspend fun <T> guarded(block: suspend () -> T): T? {
        running++
        error = null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpired) {
            endSession()
            error = SESSION_EXPIRED
            null
        } catch (e: ApiError) {
            error = if (e.isBlocked) BLOCKED else e.message
            null
        } catch (e: Offline) {
            error = e.message
            null
        } catch (e: Exception) {
            error = "Gözlənilməz xəta: ${e.message ?: e::class.simpleName}"
            null
        } finally {
            running--
        }
    }

    suspend fun login(password: String) {
        val signedIn = guarded { auth.login(email, password) } ?: return
        email = email.trim()
        owner = signedIn
        purchase.adopt(signedIn.id)
        tab = tabs.firstOrNull() ?: OwnerTab.Reports
        // "Bu gün" ekranı açılanda özü yükləyir: giriş ekranının coroutine-i ekran dəyişəndə ləğv olunur
        screen = OwnerScreen.Main
    }

    suspend fun loadToday() {
        guarded { today = auth.api.page("dashboard") }
    }

    fun select(next: OwnerTab) {
        error = null
        tab = next
    }

    /** Tətbiq yenidən önə gələndə: hazır dövrlər ("Bu gün" ...) bu günə görə yenilənir, açıq "Bu gün" yenidən yüklənir. */
    fun resume() {
        reports.period.refresh()
        returns.period.refresh()
        // İlk açılışda ekran özü yükləyir; sonrakı qayıdışlarda köhnə rəqəmlər qalmasın
        if (screen == OwnerScreen.Main && today != null) todayReloads++
    }

    /** "Geri": açıq hesabat / faktura bağlanır; bağlanacaq şey yoxdursa false. */
    fun back(): Boolean {
        if (screen != OwnerScreen.Main) return false
        return when (tab) {
            OwnerTab.Reports -> reports.close()
            OwnerTab.Invoices -> invoices.closeDetail()
            OwnerTab.Purchase -> purchase.closeSheet()
            else -> false
        }
    }

    suspend fun logout() {
        auth.logout()
        endSession()
        error = null
    }

    fun dismissError() {
        error = null
    }

    private fun endSession() {
        auth.forget()
        owner = null
        today = null
        reports.reset()
        stock.reset()
        purchase.reset()
        returns.reset()
        invoices.reset()
        tab = OwnerTab.Today
        screen = OwnerScreen.Login
    }

    companion object {
        const val SESSION_EXPIRED = "Sessiya bitib. Yenidən daxil olun."
        const val BLOCKED = "Abunəlik ödənilməyib. Ödənişdən sonra məlumat yenidən görünəcək."
    }
}

@Composable
fun OwnerApp(state: OwnerState) {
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
        when (state.screen) {
            OwnerScreen.Login -> LoginScreen(state)
            OwnerScreen.Main -> MainScreen(state)
        }
    }
}

/** E-poçt və parolla giriş (saytın admin hesabı). Son e-poçt yadda qalır, parol yox. */
@Composable
fun LoginScreen(state: OwnerState) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val submit = { if (!state.busy) scope.launch { state.login(password) } }

    Box(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("AlfaPOS Sahib", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Palette.Brand700)
            Text("Restoranınızın satışlarını telefondan izləyin. Saytdakı admin hesabınızla daxil olun.", color = Palette.Zinc500, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.email, onValueChange = { state.email = it.take(120) }, label = { Text("Email") },
                modifier = Modifier.fillMaxWidth().testTag("login_email"), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it.take(200) }, label = { Text("Parol") },
                modifier = Modifier.fillMaxWidth().testTag("login_password"), singleLine = true,
                visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                trailingIcon = {
                    IconButton(onClick = { shown = !shown }) {
                        Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (shown) "Parolu gizlət" else "Parolu göstər", tint = Palette.Zinc500)
                    }
                },
                shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            )
            state.error?.let {
                Text(it, color = Palette.Red600, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("login_error"))
            }
            PrimaryButton(
                if (state.busy) "Daxil olunur..." else "Daxil ol",
                modifier = Modifier.fillMaxWidth().testTag("login_submit"),
                enabled = !state.busy && state.email.isNotBlank() && password.isNotEmpty(),
            ) { submit() }
            Spacer(Modifier.height(24.dp))
            Text(
                "v${state.appVersion} · Kvadrat LLC", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Zinc400,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Brand500, unfocusedBorderColor = Palette.Zinc200,
    focusedContainerColor = Color.White, unfocusedContainerColor = Palette.Zinc50,
)

private fun OwnerTab.icon(): ImageVector = when (this) {
    OwnerTab.Today -> Icons.Filled.Today
    OwnerTab.Reports -> Icons.Filled.Assessment
    OwnerTab.Stock -> Icons.Filled.Inventory2
    OwnerTab.Purchase -> Icons.Filled.ShoppingCart
    OwnerTab.Returns -> Icons.Filled.RemoveShoppingCart
    OwnerTab.Invoices -> Icons.AutoMirrored.Filled.ReceiptLong
}

/** Əsas hissə: seçilmiş bölmə və altda 6 bölməli naviqasiya. */
@Composable
private fun MainScreen(state: OwnerState) {
    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state.tab) {
                OwnerTab.Today -> TodayScreen(state)
                OwnerTab.Reports -> ReportsScreen(state)
                OwnerTab.Stock -> StockScreen(state)
                OwnerTab.Purchase -> PurchaseScreen(state)
                OwnerTab.Returns -> ReturnsScreen(state)
                OwnerTab.Invoices -> InvoicesScreen(state)
            }
        }
        NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
            state.tabs.forEach { tab ->
                NavigationBarItem(
                    selected = state.tab == tab,
                    onClick = { state.select(tab) },
                    icon = { Icon(tab.icon(), null) },
                    label = { Text(tab.title, fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, fontWeight = if (state.tab == tab) FontWeight.Bold else FontWeight.Normal) },
                    modifier = Modifier.testTag("tab_${tab.title}"),
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Palette.Brand700, selectedTextColor = Palette.Brand700, indicatorColor = Palette.Brand100,
                        unselectedIconColor = Palette.Zinc500, unselectedTextColor = Palette.Zinc500,
                    ),
                )
            }
        }
    }
}
