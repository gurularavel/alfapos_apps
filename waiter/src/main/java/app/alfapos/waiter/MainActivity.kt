package app.alfapos.waiter

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.print.PrinterAddresses
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.PrefsStore
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState

/** AlfaPOS Ofisiant: telefon dik işləyir; qoşulma, giriş və sifariş vəziyyəti [WaiterState]-dədir. */
class MainActivity : ComponentActivity() {
    private val state: WaiterState by lazy {
        val prefs = PrefsStore(applicationContext, "waiter")
        val store = ConnectionStore(prefs)
        WaiterState(
            auth = WaiterAuth(store, { server -> ApiClient(server) }, BuildConfig.VERSION_NAME),
            store = store,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            appVersion = BuildConfig.VERSION_NAME,
            printers = PrinterAddresses(prefs),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Menyu → hesab → masalar, Printerlər → masalar; Masalar / PIN ekranında "geri" tətbiqi bağlayır
            BackHandler(enabled = state.screen is WaiterScreen.Order || state.screen is WaiterScreen.Menu || state.screen == WaiterScreen.Printers) { state.back() }
            WaiterApp(state)
        }
    }
}
