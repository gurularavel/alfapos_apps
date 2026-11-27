package app.alfapos.shared

/** Testlərdə sabit an vermək üçün; null olanda həqiqi saat. */
var clockOverride: (() -> Long)? = null

/** İndiki an (UTC millisaniyə). */
fun nowMillis(): Long = clockOverride?.invoke() ?: systemMillis()

/** Platformanın həqiqi saatı (UTC millisaniyə). */
expect fun systemMillis(): Long

/** Telefonun saat qurşağının həmin andakı UTC fərqi, dəqiqə ilə (Bakı: 240). */
expect fun utcOffsetMinutes(epochMillis: Long): Int
