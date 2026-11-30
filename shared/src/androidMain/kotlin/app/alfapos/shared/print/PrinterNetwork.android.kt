package app.alfapos.shared.print

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun printerNetwork(): PrinterNetwork = AndroidPrinterNetwork

private object AndroidPrinterNetwork : PrinterNetwork {
    /** Aktiv şəbəkə interfeysindəki ilk yerli IPv4 ünvanı (Wi‑Fi / kabel; mobil operator ünvanı sayılmır). */
    override fun localAddress(): Pair<String, Int>? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("rmnet") }
            .flatMap { it.interfaceAddresses }
            .firstOrNull { val a = it.address; a is Inet4Address && !a.isLoopbackAddress && a.isSiteLocalAddress }
            ?.let { it.address.hostAddress!! to it.networkPrefixLength.toInt() }
    } catch (e: Exception) {
        null
    }

    override suspend fun isOpen(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), 400); true }
        } catch (e: Exception) {
            false
        }
    }
}
