package app.alfapos.shared

import androidx.compose.ui.window.ComposeUIViewController
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.NetworkWatcher
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.ui.OwnerApp
import app.alfapos.shared.owner.ui.OwnerState
import app.alfapos.shared.print.PrinterAddresses
import app.alfapos.shared.store.ConnectionStore
import app.alfapos.shared.store.DefaultsStore
import app.alfapos.shared.store.KeychainStore
import app.alfapos.shared.waiter.WaiterAuth
import app.alfapos.shared.waiter.ui.WaiterApp
import app.alfapos.shared.waiter.ui.WaiterState
import platform.Foundation.NSBundle
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/*
 * iOS tətbiqlərinin girişi (Swift tərəfi yalnız bunları çağırır): Android MainActivity-lərinin işini görür.
 * Yeniləmə App Store-dan gəlir, ona görə `state.updates` boş qalır ("Yeniləməni yoxla" düyməsi görünmür).
 */

private fun appVersion(): String = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "1.0.0"

/** Tətbiq fona keçəndə / önə çıxanda (Android-in onStart / onStop-u). */
private fun onLifecycle(foreground: () -> Unit, background: () -> Unit) {
    val center = NSNotificationCenter.defaultCenter
    center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> foreground() }
    center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> background() }
}

/** AlfaPOS Ofisiant: qoşulma, giriş və sifariş vəziyyəti [WaiterState]-dədir (Android ilə eyni). */
@Suppress("FunctionName", "unused")
fun WaiterViewController(): UIViewController {
    val version = appVersion()
    val prefs = DefaultsStore("waiter")
    val store = ConnectionStore(prefs)
    val device = UIDevice.currentDevice
    val state = WaiterState(
        auth = WaiterAuth(store, { server -> ApiClient(server) }, version),
        store = store,
        deviceName = "${device.model} (iOS ${device.systemVersion})",
        appVersion = version,
        printers = PrinterAddresses(prefs),
    )
    // Wi‑Fi / kabel X-AlfaPOS-Net ilə gedir: server restoranın şəbəkəsini ofisiant çağırışları üçün öyrənir
    NetworkWatcher.start()
    onLifecycle(
        foreground = {
            // Fonda müddət keçibsə ilk toxunuşdan əvvəl PIN ekranı
            state.lockIfIdle()
            state.foreground = true
        },
        background = { state.foreground = false },
    )
    return ComposeUIViewController { WaiterApp(state) }
}

/** AlfaPOS Sahib: sessiya cookie-ləri Keychain-də (Android-də Keystore), parol heç vaxt saxlanmır. */
@Suppress("FunctionName", "unused")
fun OwnerViewController(): UIViewController {
    val version = appVersion()
    val state = OwnerState(
        OwnerAuth(DefaultsStore("owner"), OwnerAuth.client(session = KeychainStore("owner_session")), version),
        version,
    )
    // Gecə yarısından sonra açılanda "Bu gün" dünənə qalmasın
    onLifecycle(foreground = { state.resume() }, background = {})
    return ComposeUIViewController { OwnerApp(state) }
}
