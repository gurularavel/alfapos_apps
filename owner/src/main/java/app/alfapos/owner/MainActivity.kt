package app.alfapos.owner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope
import app.alfapos.shared.owner.OwnerAuth
import app.alfapos.shared.owner.ui.OwnerApp
import app.alfapos.shared.owner.ui.OwnerScreen
import app.alfapos.shared.owner.ui.OwnerState
import app.alfapos.shared.owner.ui.OwnerTab
import app.alfapos.shared.store.PrefsStore
import app.alfapos.shared.update.UpdateFlow
import app.alfapos.shared.update.UpdatePrompt
import app.alfapos.shared.update.Updater

/**
 * AlfaPOS Sahib: restoran sahibi alfapos.app-a e-poçt və parolla daxil olur, satışları yalnız oxuyur.
 * Sessiya yalnız proses yaşadıqca qalır; saxlanan tək şey son e-poçtdur.
 */
class MainActivity : ComponentActivity() {
    private val state: OwnerState by lazy {
        val prefs = PrefsStore(applicationContext, "owner")
        OwnerState(OwnerAuth(prefs, OwnerAuth.client(), BuildConfig.VERSION_NAME), BuildConfig.VERSION_NAME)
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
        setContent {
            // "Geri": açıq hesabat / faktura bağlanır, sonra Bu gün; Bu gün / giriş ekranında tətbiq bağlanır
            BackHandler(enabled = state.screen == OwnerScreen.Main && state.tab != OwnerTab.Today) { if (!state.back()) state.select(OwnerTab.Today) }
            OwnerApp(state)
            UpdatePrompt(update)
            // Giriş edəndən sonra yoxlanır (girişdən əvvəl restoran bilinmir)
            LaunchedEffect(state.screen) {
                if (state.screen == OwnerScreen.Main) update.check(null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Gecə yarısından sonra açılanda "Bu gün" dünənə qalmasın
        state.resume()
    }
}
