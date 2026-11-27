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
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.ui.SecondaryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Açılışda yeni versiya yoxlanır; varsa APK səssiz yüklənir və istifadəçidən soruşulur ([UpdatePrompt]):
 * "Yenilə" sistemin quraşdırma pəncərəsini açır, "Sonra" növbəti açılışa qədər susdurur. Yoxlama səssizdir:
 * internet yoxdursa və ya server cavab vermirsə istifadəçiyə heç nə göstərilmir.
 */
class UpdateFlow(private val updater: Updater, private val version: String, private val scope: CoroutineScope) {
    /** Yüklənib quraşdırılmağa hazır versiya; istifadəçi "Sonra" basanda null olur. */
    var ready: Release? by mutableStateOf(null)
        private set

    /** Quraşdırma xətası və ya icazə izahı. */
    var message: String? by mutableStateOf(null)
        private set

    private var checking: Job? = null

    private val failureListener: (String) -> Unit = { text -> message = text }

    init {
        Updater.onFailure = failureListener
    }

    /** Activity bağlananda: statik `onFailure` köhnə Activity-ni saxlamasın. */
    fun close() {
        if (Updater.onFailure === failureListener) Updater.onFailure = null
    }

    /** [key] — buluda qoşulan ofisiant telefonunun açarı (sahibdə və Windows kassaya qoşulanda null). */
    fun check(key: String?) {
        if (checking?.isActive == true || ready != null) return
        checking = scope.launch {
            try {
                val offer = updater.check(version, key) ?: return@launch
                updater.download(offer)
                ready = offer
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Səssiz: növbəti açılışda yenidən yoxlanacaq
            }
        }
    }

    fun later() {
        ready = null
    }

    fun dismissMessage() {
        message = null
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
                message = "Quraşdırma açılmadı: ${e.message}"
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
            confirmButton = { PrimaryButton("Bağla") { flow.dismissMessage() } },
            modifier = Modifier.testTag("update_message"),
        )
    }
}
