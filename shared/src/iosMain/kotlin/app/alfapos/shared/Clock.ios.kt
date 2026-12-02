package app.alfapos.shared

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.date
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMTForDate
import platform.Foundation.timeIntervalSince1970

actual fun systemMillis(): Long = (NSDate.date().timeIntervalSince1970 * 1000).toLong()

actual fun utcOffsetMinutes(epochMillis: Long): Int =
    (NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0)) / 60).toInt()
