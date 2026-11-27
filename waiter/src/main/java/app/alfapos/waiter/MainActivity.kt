package app.alfapos.waiter

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.PrefsStore
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterScreen
import app.alfapos.shared.waiter.ui.WaiterState

/** AlfaPOS Ofisiant: telefon dik işləyir; qoşulma, giriş və sifariş vəziyyəti [WaiterState]-dədir. */
class MainActivity : ComponentActivity() {
    private val state: WaiterState by lazy {
        val store = ConnectionStore(PrefsStore(applicationContext, "waiter"))
        WaiterState(
            auth = WaiterAuth(store, { server -> ApiClient(server) }, BuildConfig.VERSION_NAME),
            store = store,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            appVersion = BuildConfig.VERSION_NAME,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Menyu → hesab → masalar; Masalar / PIN ekranında "geri" tətbiqi bağlayır
            BackHandler(enabled = state.screen is WaiterScreen.Order || state.screen is WaiterScreen.Menu) { state.back() }
            WaiterApp(state)
        }
    }
}
