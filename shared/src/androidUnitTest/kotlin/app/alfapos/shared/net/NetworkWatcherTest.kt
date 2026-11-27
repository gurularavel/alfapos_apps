package app.alfapos.shared.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Ofisiant telefonu restoranın şəbəkəsini kassa kimi bildirir (X-AlfaPOS-Net); sahib tətbiqi heç vaxt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkWatcherTest {
    @After
    fun reset() {
        ApiClient.network = null
    }

    private fun caps(vararg transports: Int, unmetered: Boolean = false): NetworkCapabilities {
        val caps = ShadowNetworkCapabilities.newInstance()
        transports.forEach { shadowOf(caps).addTransportType(it) }
        if (unmetered) shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return caps
    }

    @Test
    fun only_cable_and_unmetered_wifi_count_as_the_restaurant_network() {
        assertEquals("wifi", NetworkWatcher.kind(caps(NetworkCapabilities.TRANSPORT_WIFI, unmetered = true)))
        assertNull(NetworkWatcher.kind(caps(NetworkCapabilities.TRANSPORT_WIFI)))
        assertEquals("ethernet", NetworkWatcher.kind(caps(NetworkCapabilities.TRANSPORT_ETHERNET)))
        assertNull(NetworkWatcher.kind(caps(NetworkCapabilities.TRANSPORT_CELLULAR, unmetered = true)))
        assertNull(NetworkWatcher.kind(caps(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN, unmetered = true)))
    }

    @Test
    fun start_reads_the_active_network_and_the_waiter_client_sends_it() = runBlocking {
        val context = RuntimeEnvironment.getApplication() as Context
        val manager = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, caps(NetworkCapabilities.TRANSPORT_WIFI, unmetered = true))

        NetworkWatcher.start(context)
        assertEquals("wifi", ApiClient.network)

        val sent = mutableListOf<String?>()
        val engine = MockEngine { request ->
            sent += request.headers["X-AlfaPOS-Net"]
            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        ApiClient("https://alfapos.app", engine).get("dashboard/waiter-calls")
        ApiClient("https://alfapos.app", engine, sendsNetwork = false).get("dashboard")
        assertEquals(listOf("wifi", null), sent)
    }
}
