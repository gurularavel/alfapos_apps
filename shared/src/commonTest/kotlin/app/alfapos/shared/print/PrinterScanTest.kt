package app.alfapos.shared.print

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PrinterScanTest {
    @Test
    fun scans_the_phones_own_subnet_without_itself() {
        val hosts = PrinterScan.hostsToScan("192.168.1.23", 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertFalse("192.168.1.23" in hosts)
    }

    @Test
    fun a_big_network_is_limited_to_the_phones_slash_24() {
        val hosts = PrinterScan.hostsToScan("10.0.7.40", 16)
        assertEquals("10.0.7.1", hosts.first())
        assertEquals("10.0.7.254", hosts.last())
    }

    @Test
    fun bad_address_gives_nothing() {
        assertTrue(PrinterScan.hostsToScan("not-an-ip", 24).isEmpty())
    }

    @Test
    fun scan_returns_hosts_with_an_open_port_in_order() = runTest {
        val open = setOf("192.168.1.87", "192.168.1.12")
        var progress = 0
        val found = PrinterScan.scan(PrinterScan.hostsToScan("192.168.1.23", 24), probe = { it in open }, onProgress = { progress = maxOf(progress, it) })
        assertEquals(listOf("192.168.1.12", "192.168.1.87"), found)
        assertEquals(253, progress)
    }
}
