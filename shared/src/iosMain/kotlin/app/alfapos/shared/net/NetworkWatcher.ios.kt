package app.alfapos.shared.net

import platform.Network.nw_interface_type_wired
import platform.Network.nw_interface_type_wifi
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_uses_interface_type
import platform.darwin.dispatch_get_main_queue

/**
 * Android NetworkWatcher-in iOS tayı (NWPathMonitor): telefon kabel və ya limitsiz Wi‑Fi-dadırsa [ApiClient.network]
 * "ethernet" / "wifi" olur, mobil internetdə və bahalı (hotspot) şəbəkədə null. Prosesdə bir dəfə başladılır.
 */
object NetworkWatcher {
    private var monitor: nw_path_monitor_t = null

    fun start() {
        if (monitor != null) return
        val created = nw_path_monitor_create() ?: return
        monitor = created
        nw_path_monitor_set_update_handler(created) { path ->
            ApiClient.network = when {
                path == null || nw_path_get_status(path) != nw_path_status_satisfied -> null
                nw_path_is_expensive(path) -> null
                nw_path_uses_interface_type(path, nw_interface_type_wired) -> "ethernet"
                nw_path_uses_interface_type(path, nw_interface_type_wifi) -> "wifi"
                else -> null
            }
        }
        nw_path_monitor_set_queue(created, dispatch_get_main_queue())
        nw_path_monitor_start(created)
    }
}
