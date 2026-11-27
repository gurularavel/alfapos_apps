package app.alfapos.shared

/** İndiki an (UTC millisaniyə). */
expect fun nowMillis(): Long

/** Telefonun saat qurşağının həmin andakı UTC fərqi, dəqiqə ilə (Bakı: 240). */
expect fun utcOffsetMinutes(epochMillis: Long): Int
