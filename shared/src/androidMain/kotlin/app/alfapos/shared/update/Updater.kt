package app.alfapos.shared.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Serverin təklif etdiyi yeni versiya (`HubRelease::forAndroid()`): ünvan imzalıdır və 12 saat işləyir. */
data class Release(val version: String, val url: String, val size: Long, val sha256: String, val notes: String?)

/**
 * Kassanın Updater-i kimi, ofisiant (`app = "waiter"`) və sahib (`app = "owner"`) tətbiqləri üçün: buluddan yeni versiyanı
 * soruşur, APK-nı yükləyib sha256 ilə yoxlayır, "Yenilə" basanda quraşdırma sessiyası açılır (istifadəçi sistemin
 * pəncərəsində təsdiqləyir). Soruşan klient `api`-dir: sahib tətbiqində giriş etmiş sessiya (restoran ondan bilinir),
 * ofisiantda cihazın açarı `check(key = ...)` ilə gedir.
 */
class Updater(private val context: Context, val app: String, private val api: ApiClient) {
    private val dir = File(context.cacheDir, "updates")

    /** Yalnız testlər üçün: istehsalda yükləmə ünvanı yalnız https ola bilər. */
    internal var allowAnyScheme = false

    /** Yeni versiya varsa onun məlumatı, yoxdursa null. [key] — buluda qoşulan ofisiant telefonunun açarı. */
    suspend fun check(version: String, key: String?): Release? {
        val response = api.post("api/android/update", mapOf("version" to version, "key" to key, "app" to app))
        val update = response["update"]
        if (update.isNull) return null
        return Release(
            version = update["version"].str ?: return null,
            url = update["url"].str ?: return null,
            size = update["size"].long,
            sha256 = update["sha256"].str.orEmpty(),
            notes = update["notes"].str?.takeIf { it.isNotBlank() },
        )
    }

    private fun fileFor(release: Release) = File(dir, "AlfaPOS-$app-${release.version}.apk")

    /** Bu versiya əvvəl yüklənib və fayl zədəli deyil. */
    fun isDownloaded(release: Release): Boolean =
        fileFor(release).let { it.exists() && release.sha256.isNotEmpty() && hash(it) == release.sha256 }

    /** APK-nı yükləyir (əvvəl yüklənibsə yenidən yükləmir) və sha256-nı yoxlayır. */
    suspend fun download(release: Release): File = withContext(Dispatchers.IO) {
        if (release.sha256.isEmpty()) throw ApiError(0, "Yoxlama kodu yoxdur.")
        dir.mkdirs()
        val file = fileFor(release)
        if (isDownloaded(release)) return@withContext file
        // Köhnə yüklənmiş versiyalar yer tutmasın
        dir.listFiles()?.forEach { it.delete() }
        val partial = File(dir, "download.part")
        val url = URL(release.url)
        if (!allowAnyScheme && !url.protocol.equals("https", ignoreCase = true)) {
            throw ApiError(0, "Yeniləmə ünvanı təhlükəsiz deyil (https deyil), yüklənmədi.")
        }
        try {
            val connection = url.openConnection()
            if (connection is HttpURLConnection) {
                connection.connectTimeout = 10_000
                connection.readTimeout = 60_000
                if (connection.responseCode !in 200..299) throw ApiError(connection.responseCode, "Yeniləmə yüklənmədi (${connection.responseCode}).")
            }
            connection.getInputStream().use { input -> partial.outputStream().use { out -> input.copyTo(out) } }
        } catch (e: IOException) {
            partial.delete()
            throw ApiError(0, "Yeniləmə yüklənmədi: ${e.message ?: "şəbəkə yoxdur"}")
        }
        if (hash(partial) != release.sha256) {
            partial.delete()
            throw ApiError(0, "Yüklənmiş fayl zədəlidir, növbəti yoxlamada yenidən yüklənəcək.")
        }
        partial.renameTo(file)
        file
    }

    /** Quraşdırma alınmayanda: son versiyanı brauzerdə açır (yüklənən faylı istifadəçi özü quraşdırır). */
    fun openInBrowser() {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(publicLink(app))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Android 8+: proqrama "naməlum mənbələrdən quraşdırma" icazəsi bir dəfə verilməlidir. */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** İcazə səhifəsini açır (istifadəçi "İcazə ver" düyməsini yandırıb geri qayıdır). */
    fun openInstallPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * Yüklənmiş APK-nı quraşdırır: PackageInstaller sessiyası, təsdiq pəncərəsi [InstallReceiver]-dən açılır, xəta
     * [onFailure]-a qayıdır. Sessiya açılmasa (bəzi firmaların sistemi), köhnə üsul: sistemin quraşdırma pəncərəsi.
     * Eyni imzalı APK köhnənin üstünə qurulur, məlumatlar qalır. Əvvəl [download] çağırılmalıdır.
     */
    fun install(release: Release) {
        check(isDownloaded(release)) { "Yeniləmə yüklənməyib." }
        val file = fileFor(release)
        try {
            installWithSession(file)
        } catch (e: Exception) {
            installWithViewer(file)
        }
    }

    private fun installWithSession(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            try { installer.abandonSession(id) } catch (_: Exception) { }
            throw e
        }
    }

    /** Köhnə üsul: sistemin quraşdırma pəncərəsi faylla açılır (nəticə proqrama qayıtmır). */
    private fun installWithViewer(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Quraşdırma xətasını ekranda göstərir ([InstallReceiver] buradan xəbər verir). */
        @Volatile
        var onFailure: ((String) -> Unit)? = null

        fun report(message: String) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { onFailure?.invoke(message) }
        }

        /**
         * Sistemin təsdiq pəncərəsini açan: açıq Activity (önündə olan pəncərə). Xiaomi / Redmi kimi telefonlar fondan
         * (BroadcastReceiver-dən) açılan pəncərəni səssizcə bloklayır, Activity-dən açılan isə həmişə açılır.
         */
        @Volatile
        var onConfirm: ((Intent) -> Unit)? = null

        /** [InstallReceiver]: təsdiq pəncərəsi Activity-dən açılır; Activity yoxdursa köhnə üsulla, receiver-dən. */
        fun confirm(context: Context, intent: Intent) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val opened = try {
                    onConfirm?.invoke(intent) != null
                } catch (e: Exception) {
                    false
                }
                if (!opened) {
                    try {
                        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) {
                        onFailure?.invoke("Quraşdırma pəncərəsi açılmadı: ${e.message}")
                    }
                }
            }
        }

        /** Hamıya açıq son versiyanın linki (brauzerdən əl ilə yükləmək üçün). */
        fun publicLink(app: String): String = "https://alfapos.app/release/" + if (app == "waiter") "o" else "s"

        /** Sistemin xəta kodu istifadəçi üçün başa düşülən mətnə. */
        fun failureText(status: Int, detail: String?): String = when (status) {
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Telefonda yer çatmır: bir az yer boşaldıb yenidən \"Yenilə\" basın."
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "Quraşdırılmış tətbiq başqa imza ilə qurulub: köhnəni silib yenidən quraşdırın."
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Bu telefon yeni versiyaya uyğun deyil."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Quraşdırmanı telefonun qoruması (Play Protect və ya administrator) dayandırdı."
            PackageInstaller.STATUS_FAILURE_INVALID -> "Yüklənmiş fayl yararsızdır, növbəti yoxlamada yenidən yüklənəcək."
            else -> "Yeniləmə quraşdırılmadı" + (detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ".")
        }
    }
}
