package app.alfapos.shared.waiter

import app.alfapos.shared.nowMillis
import app.alfapos.shared.utcOffsetMinutes

/**
 * Rezerv tarixləri (kassanın Reservations.kt When-i, java.util-siz). Gün "yyyy-MM-dd", saat "HH:mm".
 * Server `reserved_at`-ı UTC ISO verir, yeni rezervi isə restoranın (telefonun) yerli vaxtı kimi qəbul edir.
 */
object Dates {
    private const val DAY_MS = 86_400_000L

    fun today(now: Long = nowMillis(), offset: (Long) -> Int = ::utcOffsetMinutes): String {
        val local = now + offset(now) * 60_000L
        return day(local.floorDiv(DAY_MS))
    }

    /** Növbəti tam saat (yeni rezervin defoltu, kassa kimi): gün və "HH:00". */
    fun nextHour(now: Long = nowMillis(), offset: (Long) -> Int = ::utcOffsetMinutes): Pair<String, String> {
        val local = now + offset(now) * 60_000L + 3_600_000L
        val days = local.floorDiv(DAY_MS)
        val hour = local.mod(DAY_MS) / 3_600_000L
        return day(days) to "${two(hour)}:00"
    }

    /** İndiki saat "HH:mm" (telefonun yerli vaxtı): biznes lunch satış saatı üçün. */
    fun time(now: Long = nowMillis(), offset: (Long) -> Int = ::utcOffsetMinutes): String {
        val minutes = (now + offset(now) * 60_000L).mod(DAY_MS) / 60_000L
        return "${two(minutes / 60)}:${two(minutes % 60)}"
    }

    /** Çekdəki an: "27.11.2026 14:05" (telefonun yerli vaxtı). */
    fun stamp(now: Long = nowMillis(), offset: (Long) -> Int = ::utcOffsetMinutes): String {
        val local = now + offset(now) * 60_000L
        val minutes = local.mod(DAY_MS) / 60_000L
        return shown(day(local.floorDiv(DAY_MS))) + " ${two(minutes / 60)}:${two(minutes % 60)}"
    }

    fun shift(day: String, days: Int): String = parseDay(day)?.let { day(it + days) } ?: day

    /** Həmin həftənin bazar ertəsi (1970-01-01 cümə axşamıdır). */
    fun weekStart(day: String): String = parseDay(day)?.let { day(it - (it + 3).mod(7L)) } ?: day

    /** Ayın birinci günü. */
    fun monthStart(day: String): String = if (parseDay(day) != null) day.take(8) + "01" else day

    /** Ayın son günü. */
    fun monthEnd(day: String): String {
        if (parseDay(day) == null) return day
        val y = day.take(4).toLong()
        val m = day.substring(5, 7).toLong()
        val next = if (m == 12L) daysFromCivil(y + 1, 1, 1) else daysFromCivil(y, m + 1, 1)
        return day(next - 1)
    }

    /** İl və ay → həmin ayın birinci günü: (2026, 11) → "2026-11-01". */
    fun firstOf(year: Int, month: Int): String = "${year.toString().padStart(4, '0')}-${two(month.toLong())}-01"

    /** Gün → UTC gecə yarısının millisaniyəsi (tarix seçicisi üçün); oxunmayanda null. */
    fun utcMillis(day: String): Long? = parseDay(day)?.let { it * DAY_MS }

    /** Tarix seçicisinin UTC millisaniyəsi → "yyyy-MM-dd". */
    fun fromUtcMillis(millis: Long): String = day(millis.floorDiv(DAY_MS))

    /** "Bu gün", "Sabah" və ya "20.11.2026". */
    fun title(day: String, today: String = today()): String = when (day) {
        today -> "Bu gün"
        shift(today, 1) -> "Sabah"
        else -> shown(day)
    }

    /** "2026-11-20" → "20.11.2026". */
    fun shown(day: String): String = day.split('-').takeIf { it.size == 3 }?.reversed()?.joinToString(".") ?: day

    /** UTC ISO ("2026-11-17T15:30:00.000000Z") → yerli gün və saat; oxunmayanda null. */
    fun local(iso: String?, offset: (Long) -> Int = ::utcOffsetMinutes): Pair<String, String>? {
        if (iso == null || iso.length < 16 || iso[10] != 'T') return null
        val days = parseDay(iso.substring(0, 10)) ?: return null
        val hour = iso.substring(11, 13).toIntOrNull() ?: return null
        val minute = iso.substring(14, 16).toIntOrNull() ?: return null
        val utc = days * DAY_MS + hour * 3_600_000L + minute * 60_000L
        val local = utc + offset(utc) * 60_000L
        val minutes = local.mod(DAY_MS) / 60_000L
        return day(local.floorDiv(DAY_MS)) to "${two(minutes / 60)}:${two(minutes % 60)}"
    }

    /** "19:30" → 1170 dəqiqə. */
    fun minutes(time: String): Int = (time.take(2).toIntOrNull() ?: 0) * 60 + (time.drop(3).take(2).toIntOrNull() ?: 0)

    private fun two(value: Long) = value.toString().padStart(2, '0')

    private fun parseDay(text: String): Long? {
        val parts = text.split('-')
        if (parts.size != 3) return null
        val y = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull()?.takeIf { it in 1..12 } ?: return null
        val d = parts[2].toLongOrNull()?.takeIf { it in 1..31 } ?: return null
        return daysFromCivil(y, m, d)
    }

    /** 1970-01-01-dən bəri gün → "yyyy-MM-dd" (H. Hinnant-ın civil_from_days alqoritmi). */
    private fun day(epochDay: Long): String {
        val z = epochDay + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return "${y.toString().padStart(4, '0')}-${two(m)}-${two(d)}"
    }

    private fun daysFromCivil(year: Long, m: Long, d: Long): Long {
        val y = if (m <= 2) year - 1 else year
        val era = y.floorDiv(400L)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
