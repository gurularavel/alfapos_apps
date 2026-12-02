package app.alfapos.shared.print

import app.alfapos.shared.net.Sockets
import io.ktor.network.sockets.aSocket
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import platform.posix.AF_INET
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.sockaddr_in
import kotlinx.cinterop.CPointerVar

actual fun printerNetwork(): PrinterNetwork = IosPrinterNetwork

private object IosPrinterNetwork : PrinterNetwork {
    /** Wi‑Fi / kabel interfeysinin (en0, en1…) yerli IPv4 ünvanı və maskası; mobil operatorun pdp_ip-si sayılmır. */
    @OptIn(ExperimentalForeignApi::class)
    override fun localAddress(): Pair<String, Int>? = memScoped {
        val list = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(list.ptr) != 0) return@memScoped null
        try {
            var cursor = list.value
            while (cursor != null) {
                val entry = cursor.pointed
                val name = entry.ifa_name?.toKString().orEmpty()
                val addr = entry.ifa_addr
                val mask = entry.ifa_netmask
                if (name.startsWith("en") && addr != null && mask != null && addr.pointed.sa_family.toInt() == AF_INET) {
                    val ip = ipv4(addr.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr)
                    val prefix = mask.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr.countOneBits()
                    if (isSiteLocal(ip)) return@memScoped ip to prefix
                }
                cursor = entry.ifa_next
            }
            null
        } finally {
            freeifaddrs(list.value)
        }
    }

    override suspend fun isOpen(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            withTimeout(400) { aSocket(Sockets.selector).tcp().connect(host, port) }.close()
            true
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            false
        }
    }

    /** s_addr şəbəkə sırasındadır (big-endian), iOS little-endian: birinci bayt ən kiçik bitlərdədir. */
    private fun ipv4(raw: UInt): String = listOf(0, 8, 16, 24).joinToString(".") { ((raw shr it) and 0xFFu).toString() }

    private fun isSiteLocal(ip: String): Boolean {
        val p = ip.split('.').map { it.toInt() }
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }
}
