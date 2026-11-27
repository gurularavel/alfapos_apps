package app.alfapos.shared

import java.util.TimeZone

actual fun systemMillis(): Long = System.currentTimeMillis()

actual fun utcOffsetMinutes(epochMillis: Long): Int = TimeZone.getDefault().getOffset(epochMillis) / 60_000
