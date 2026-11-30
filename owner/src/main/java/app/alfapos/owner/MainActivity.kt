package app.alfapos.owner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.ui.OwnerApp
import app.alfapos.shared.owner.ui.OwnerScreen
import app.alfapos.shared.owner.ui.OwnerState
import app.alfapos.shared.owner.ui.OwnerTab
import app.alfapos.shared.store.PrefsStore
import app.alfapos.shared.store.SecureStore
import app.alfapos.shared.update.UpdateFlow
import app.alfapos.shared.update.UpdatePrompt
import app.alfapos.shared.update.Updater
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * AlfaPOS Sahib: restoran sahibi alfapos.app-a e-poçt və parolla daxil olur, satışları yalnız oxuyur.
 * Sessiya cookie-ləri şifrələnmiş saxlanır (Android Keystore): tətbiq yenidən açılanda giriş qalır, server sessiyanı
 * bitmiş sayanda giriş ekranı çıxır və saxlanan sessiya silinir. Parol heç vaxt saxlanmır.
 */
class MainActivity : ComponentActivity() {
    private val state: OwnerState by lazy {
        val prefs = PrefsStore(applicationContext, "owner")
        val session = SecureStore(applicationContext, "owner_session")
        OwnerState(OwnerAuth(prefs, OwnerAuth.client(session = session), BuildConfig.VERSION_NAME), BuildConfig.VERSION_NAME)
    }

    /** Yeniləmə giriş etmiş sessiya ilə soruşulur: server restoranı oradan tanıyır və ona göndərilmiş versiyanı verir. */
    private val update by lazy {
        UpdateFlow(Updater(applicationContext, "owner", state.api), BuildConfig.VERSION_NAME, lifecycleScope)
    }

    override fun onDestroy() {
        update.close()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state.updates = update
        // Təsdiq pəncərəsi Activity-dən açılır: Xiaomi / Redmi fondan açılanı bloklayır
        update.confirmLauncher = { startActivity(it) }
        // Giriş edəndən sonra (girişdən əvvəl restoran bilinmir), tətbiq önə çıxanda: dərhal, sonra hər saat
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { state.screen == OwnerScreen.Main }.collectLatest { signedIn -> if (signedIn) update.run { null } }
            }
        }
        setContent {
            // "Geri": açıq hesabat / faktura bağlanır, sonra Bu gün; Bu gün / giriş ekranında tətbiq bağlanır
            BackHandler(enabled = state.screen == OwnerScreen.Main && state.tab != OwnerTab.Today) { if (!state.back()) state.select(OwnerTab.Today) }
            OwnerApp(state)
            UpdatePrompt(update)
        }
    }

    override fun onResume() {
        super.onResume()
        // Gecə yarısından sonra açılanda "Bu gün" dünənə qalmasın
        state.resume()
    }
}
