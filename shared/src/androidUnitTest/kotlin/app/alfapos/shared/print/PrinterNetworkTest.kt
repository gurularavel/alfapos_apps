package app.alfapos.shared.print

import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterNetworkTest {
    @Test
    fun is_open_detects_a_listening_port() = runBlocking {
        ServerSocket(0).use { server ->
            assertTrue(printerNetwork().isOpen("127.0.0.1", server.localPort))
        }
        assertFalse(printerNetwork().isOpen("127.0.0.1", 1))
    }
}
