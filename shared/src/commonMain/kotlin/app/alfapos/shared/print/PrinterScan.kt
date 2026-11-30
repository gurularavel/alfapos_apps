package app.alfapos.shared.print

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Telefonun şəbəkəsi (testdə saxtası qoyulur): öz IPv4 ünvanı və 9100 portunun yoxlanması. */
interface PrinterNetwork {
    /** Telefonun IPv4 ünvanı və şəbəkə maskası (məs. 192.168.1.23 to 24); Wi‑Fi / kabel yoxdursa null. */
    fun localAddress(): Pair<String, Int>?

    /** Port açıqdırsa true (qısa gözləmə: LAN-da printer dərhal cavab verir). */
    suspend fun isOpen(host: String, port: Int = PrinterScan.PORT): Boolean
}

/** Android-də real şəbəkə; iOS hissəsi sonrakı mərhələdədir. */
expect fun printerNetwork(): PrinterNetwork

/**
 * Şəbəkədəki çek printerlərini tapır (kassanın PrinterScan-ı): telefonun şəbəkəsindəki ünvanlarda 9100 portu (ESC/POS çapı) yoxlanır.
 */
object PrinterScan {
    const val PORT = 9100

    /** Yoxlanacaq ünvanlar: telefonun şəbəkəsi, ən çox /24 (254 ünvan); telefonun öz ünvanı buraxılır. */
    fun hostsToScan(ip: String, prefix: Int): List<String> {
        val parts = ip.split('.').map { it.toIntOrNull() ?: return emptyList() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return emptyList()
        val self = parts.fold(0L) { acc, part -> (acc shl 8) or part.toLong() }
        val bits = prefix.coerceIn(24, 30)
        val mask = (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
        val network = self and mask
        val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
        return ((network + 1) until broadcast).filter { it != self }.map { value ->
            listOf(24, 16, 8, 0).joinToString(".") { shift -> ((value shr shift) and 0xFF).toString() }
        }
    }

    /** Bütün ünvanları paralel yoxlayır; tapılan printerlər ünvan sırası ilə. progress: yoxlanmış ünvan sayı. */
    /**
     * Bütün ünvanları paralel yoxlayır; tapılan printerlər ünvan sırası ilə. progress: yoxlanmış ünvan sayı.
     * Yoxlama çağıranın dispatcher-ində gedir, [probe] özü bloklayıcı işi uyğun axına keçirməlidir (Android-də IO).
     */
    suspend fun scan(hosts: List<String>, probe: suspend (String) -> Boolean, onProgress: (Int) -> Unit = {}): List<String> {
        var done = 0
        val counter = Mutex()
        val gate = Semaphore(48)
        return coroutineScope {
            hosts.map { host ->
                async {
                    gate.withPermit {
                        val open = probe(host)
                        val count = counter.withLock { ++done }
                        onProgress(count)
                        if (open) host else null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }
}
