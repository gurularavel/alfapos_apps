package app.alfapos.shared.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.Offline
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Yeni versiya kassa kimi yoxlanır: tətbiq önə çıxanda dərhal (son yoxlamadan 1 saat keçibsə), sonra hər saat ([run]);
 * əl ilə də yoxlamaq olur ([checkNow]). Varsa APK səssiz yüklənir və istifadəçidən soruşulur ([UpdatePrompt]):
 * "Yenilə" sistemin quraşdırma pəncərəsini açır, "Sonra" sualı növbəti saatlıq yoxlamaya qədər susdurur. Avtomatik
 * yoxlama səssizdir: internet yoxdursa və ya server cavab vermirsə istifadəçiyə heç nə göstərilmir.
 */
class UpdateFlow(
    private val updater: Updater,
    override val version: String,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : AppUpdates {
    /** Yüklənib quraşdırılmağa hazır versiya; istifadəçi "Sonra" basanda null olur. */
    var ready: Release? by mutableStateOf(null)
        private set

    /** Quraşdırma xətası, icazə izahı və ya əl ilə yoxlamanın nəticəsi. */
    var message: String? by mutableStateOf(null)
        private set

    private var isChecking by mutableStateOf(false)
    override val checking: Boolean get() = isChecking

    /** Son yoxlama vaxtı: yalnız yaddaşda (tətbiq yenidən açılanda ilk yoxlama dərhal olur). */
    private var lastCheck: Long? = null

    /** Bu açılışda yüklənmiş versiya: eyni versiya yenidən yüklənmir. */
    private var downloaded: String? = null

    /** Açarın mənbəyi: [run] verir, [checkNow] ondan oxuyur. */
    private var keySource: () -> String? = { null }

    /** Quraşdırma alınmadı: mesaj pəncərəsində "Brauzerdən yüklə" düyməsi də göstərilir. */
    var offerBrowser: Boolean by mutableStateOf(false)
        private set

    /** Sistemin təsdiq pəncərəsini açan (Activity verir: `startActivity`). */
    var confirmLauncher: ((android.content.Intent) -> Unit)? = null

    private val failureListener: (String) -> Unit = { text -> failed(text) }
    private val confirmListener: (android.content.Intent) -> Unit = { intent ->
        val launch = confirmLauncher ?: throw IllegalStateException("pəncərə yoxdur")
        launch(intent)
    }

    init {
        Updater.onFailure = failureListener
        Updater.onConfirm = confirmListener
    }

    /** Activity bağlananda: statik dinləyicilər köhnə Activity-ni saxlamasın. */
    fun close() {
        if (Updater.onFailure === failureListener) Updater.onFailure = null
        if (Updater.onConfirm === confirmListener) Updater.onConfirm = null
    }

    private fun failed(text: String) {
        message = text
        offerBrowser = true
    }

    /** "Brauzerdən yüklə": son versiyanın linki brauzerdə açılır. */
    fun openInBrowser() {
        message = null
        offerBrowser = false
        try {
            updater.openInBrowser()
        } catch (e: Exception) {
            message = "Brauzer açılmadı. Linki əl ilə açın: " + Updater.publicLink(updater.app)
        }
    }

    /**
     * Avtomatik yoxlama dövrü: ön planda (`repeatOnLifecycle(STARTED)` içində) çağırılır. Son yoxlamadan 1 saat
     * keçibsə dərhal yoxlayır, sonra hər 60 dəqiqədən bir. [key] — buluda qoşulan ofisiant telefonunun açarı
     * (sahibdə və Windows kassaya qoşulanda null).
     */
    suspend fun run(key: () -> String?) {
        keySource = key
        while (true) {
            delay(UpdatePolicy.waitMs(lastCheck, clock()))
            lastCheck = clock()
            autoCheck(key())
        }
    }

    private suspend fun autoCheck(key: String?) {
        if (isChecking) return
        isChecking = true
        try {
            val offer = updater.check(version, key)
            when (UpdatePolicy.decide(offer?.version, downloaded)) {
                UpdatePolicy.Action.Nothing -> Unit
                UpdatePolicy.Action.Download -> {
                    updater.download(offer!!)
                    downloaded = offer.version
                    ready = offer
                }
                UpdatePolicy.Action.Ask -> if (ready == null) ready = offer
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Səssiz: növbəti saatlıq yoxlamada yenidən
        } finally {
            isChecking = false
        }
    }

    /** "Yeniləməni yoxla" düyməsi: açar [run]-dan götürülür. */
    override fun checkNow() = checkNow(keySource())

    /** Əl ilə yoxlama: nəticə [message] ilə göstərilir. */
    fun checkNow(key: String?) {
        if (isChecking) return
        isChecking = true
        scope.launch {
            try {
                val offer = updater.check(version, key)
                when (UpdatePolicy.decide(offer?.version, downloaded)) {
                    UpdatePolicy.Action.Nothing -> message = "Ən son versiyadır ($version)."
                    UpdatePolicy.Action.Download -> {
                        message = "Yeni versiya ${offer!!.version} yüklənir..."
                        updater.download(offer)
                        downloaded = offer.version
                        message = null
                        ready = offer
                    }
                    UpdatePolicy.Action.Ask -> ready = offer
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Offline) {
                message = "Yeniləməni yoxlamaq üçün internet lazımdır."
            } catch (e: Exception) {
                message = "Yeniləmə yoxlanmadı: ${e.message}"
            } finally {
                isChecking = false
            }
        }
    }

    fun later() {
        ready = null
    }

    fun dismissMessage() {
        message = null
        offerBrowser = false
    }

    companion object {
        const val STUCK_AFTER_MS = 60_000L
    }

    /** "Yenilə": icazə yoxdursa əvvəl icazə səhifəsi açılır, sonra sistemin quraşdırma pəncərəsi. */
    fun install() {
        val release = ready ?: return
        if (!updater.canInstall()) {
            message = "Bir dəfəlik: açılan səhifədə bu tətbiq üçün icazəni yandırın, geri qayıdıb yenidən \"Yenilə\" basın."
            updater.openInstallPermission()
            return
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { updater.install(release) }
                ready = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed("Quraşdırma açılmadı: ${e.message}")
                return@launch
            }
            // Uğurlu quraşdırmada proses bağlanır və bura çatmır. Bir dəqiqədən sonra hələ də buradayıqsa,
            // telefon quraşdırmanı səssizcə dayandırıb (bəzi Xiaomi / Redmi): brauzerdən yükləməyi təklif et.
            delay(STUCK_AFTER_MS)
            if (message == null) {
                failed("Yeniləmə quraşdırılmadı. Bəzi telefonlar (Xiaomi, Redmi) tətbiq daxilindən quraşdırmaya icazə vermir. \"Brauzerdən yüklə\" basın, yüklənən faylı açıb quraşdırın.")
            }
        }
    }
}

/** Yeniləmə sualı: "Versiya X hazırdır" + nə dəyişib, "Yenilə" / "Sonra"; xəta olanda mətn pəncərəsi. */
@Composable
fun UpdatePrompt(flow: UpdateFlow) {
    val release = flow.ready
    val message = flow.message
    if (release != null && message == null) {
        AlertDialog(
            onDismissRequest = { flow.later() },
            title = { Text("Yeni versiya ${release.version} hazırdır", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Yeniləmə yükləndi. İndi quraşdırmaq istəyirsiniz?", fontSize = 15.sp)
                    release.notes?.let { Text(it, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                }
            },
            confirmButton = { PrimaryButton("Yenilə", Modifier.testTag("update_install")) { flow.install() } },
            dismissButton = { SecondaryButton("Sonra", Modifier.testTag("update_later")) { flow.later() } },
            modifier = Modifier.testTag("update_prompt"),
        )
    }
    if (message != null) {
        AlertDialog(
            onDismissRequest = { flow.dismissMessage() },
            text = { Text(message, fontSize = 15.sp) },
            confirmButton = {
                if (flow.offerBrowser) {
                    PrimaryButton("Brauzerdən yüklə", Modifier.testTag("update_browser")) { flow.openInBrowser() }
                } else {
                    PrimaryButton("Bağla") { flow.dismissMessage() }
                }
            },
            dismissButton = if (flow.offerBrowser) {
                { SecondaryButton("Bağla") { flow.dismissMessage() } }
            } else {
                null
            },
            modifier = Modifier.testTag("update_message"),
        )
    }
}
