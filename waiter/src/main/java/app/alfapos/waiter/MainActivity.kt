package app.alfapos.waiter

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.NetworkWatcher
import app.alfapos.shared.print.PrinterAddresses
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.PrefsStore
import app.alfapos.shared.update.UpdateFlow
import app.alfapos.shared.update.UpdatePrompt
import app.alfapos.shared.update.Updater
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState
import kotlinx.coroutines.launch

/** AlfaPOS Ofisiant: telefon dik işləyir; qoşulma, giriş və sifariş vəziyyəti [WaiterState]-dədir. */
class MainActivity : ComponentActivity() {
    private val prefs by lazy { PrefsStore(applicationContext, "waiter") }
    private val store by lazy { ConnectionStore(prefs) }

    private val state: WaiterState by lazy {
        WaiterState(
            auth = WaiterAuth(store, { server -> ApiClient(server) }, BuildConfig.VERSION_NAME),
            store = store,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            appVersion = BuildConfig.VERSION_NAME,
            printers = PrinterAddresses(prefs),
        )
    }

    /** Yeniləmə həmişə buluddan soruşulur; Windows kassaya qoşulan telefonun bulud açarı yoxdur (yalnız hamıya açıq versiyalar). */
    private val update by lazy {
        UpdateFlow(Updater(applicationContext, "waiter", ApiClient(WaiterAuth.CLOUD_URL)), BuildConfig.VERSION_NAME, lifecycleScope)
    }

    override fun onDestroy() {
        update.close()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Menyu → hesab → masalar, Printerlər → masalar; Masalar / PIN ekranında "geri" tətbiqi bağlayır
            BackHandler(enabled = state.screen is WaiterScreen.Order || state.screen is WaiterScreen.Menu || state.screen == WaiterScreen.Printers) { state.back() }
            WaiterApp(state)
            UpdatePrompt(update)
        }
        state.updates = update
        // Təsdiq pəncərəsi Activity-dən açılır: Xiaomi / Redmi fondan açılanı bloklayır
        update.confirmLauncher = { startActivity(it) }
        // Kassa kimi: tətbiq önə çıxanda (son yoxlamadan 1 saat keçibsə) və sonra hər saat yeni versiya yoxlanır
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { update.run { store.load()?.takeUnless { it.viaHub }?.deviceKey } }
        }
        // Kassa kimi: Wi-Fi / kabel X-AlfaPOS-Net ilə gedir, server restoranın şəbəkəsini ofisiant çağırışları üçün öyrənir
        NetworkWatcher.start(applicationContext)
    }

    /** Fon yoxlamaları (masalar, çağırışlar) yalnız tətbiq görünəndə gedir. */
    override fun onStart() {
        super.onStart()
        // Fonda müddət keçibsə ilk toxunuşdan əvvəl PIN ekranı
        state.lockIfIdle()
        state.foreground = true
    }

    override fun onStop() {
        state.foreground = false
        super.onStop()
    }
}
