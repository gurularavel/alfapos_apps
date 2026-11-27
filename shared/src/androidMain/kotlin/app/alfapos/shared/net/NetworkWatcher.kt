package app.alfapos.shared.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Kassanın watchNetwork-u: telefonun hansı şəbəkədə olduğunu [ApiClient.network]-ə yazır, klient onu
 * X-AlfaPOS-Net başlığı ilə göndərir. Server restoranın öz şəbəkəsini (ofisiant çağırışları üçün) yalnız
 * kabel və ya adi Wi-Fi-dan öyrənir. Sahib tətbiqi bunu işlətmir (sendsNetwork = false).
 */
object NetworkWatcher {
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** Prosesdə bir dəfə qeyd olunur (Activity yenidən yaranında təkrar callback yığılmasın). */
    fun start(context: Context) {
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        ApiClient.network = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }?.let(::kind)
        if (callback != null) return
        try {
            callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    ApiClient.network = kind(capabilities)
                }

                override fun onLost(network: Network) {
                    ApiClient.network = null
                }
            }.also { manager.registerDefaultNetworkCallback(it) }
        } catch (_: RuntimeException) {
            // Callback limiti və ya icazə yoxdur: başlıq sadəcə göndərilmir
        }
    }

    /** Restoranın öz interneti: kabel və ya limitsiz Wi-Fi. Mobil internetin, hotspotun və VPN-in IP-si restoranın deyil. */
    fun kind(capabilities: NetworkCapabilities): String? = when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> null
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> "wifi"
        else -> null
    }
}
