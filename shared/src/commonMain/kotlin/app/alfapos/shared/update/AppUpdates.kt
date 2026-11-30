package app.alfapos.shared.update

/** Ekranların yeniləmə vəziyyətinə baxışı: versiya, yoxlama gedirmi, əl ilə yoxlama. Android-də `UpdateFlow` həyata keçirir. */
interface AppUpdates {
    val version: String
    val checking: Boolean
    fun checkNow()
}

/** Avtomatik yoxlamanın qərarları (kassa kimi: hər saat). Saf məntiq olduğundan Android-siz test olunur. */
object UpdatePolicy {
    const val INTERVAL_MS = 60 * 60_000L

    /** Avtomatik yoxlamada nə etməli. */
    enum class Action { Nothing, Download, Ask }

    /** Son yoxlamadan 1 saat keçibsə (və ya heç yoxlanmayıbsa) yoxlamaq lazımdır. */
    fun due(lastCheck: Long?, now: Long): Boolean = lastCheck == null || now - lastCheck >= INTERVAL_MS

    /** Növbəti yoxlamaya qədər gözləmə (millisaniyə). */
    fun waitMs(lastCheck: Long?, now: Long): Long = if (lastCheck == null) 0 else (INTERVAL_MS - (now - lastCheck)).coerceIn(0, INTERVAL_MS)

    /**
     * [offered] serverin təklif etdiyi versiya (yoxdursa null), [downloaded] artıq yüklənmiş versiya.
     * Eyni versiya yenidən yüklənmir, amma sual "Sonra"dan sonra da yenidən göstərilir.
     */
    fun decide(offered: String?, downloaded: String?): Action = when {
        offered == null -> Action.Nothing
        offered == downloaded -> Action.Ask
        else -> Action.Download
    }
}
