package app.alfapos.shared.store

import platform.Foundation.NSUserDefaults

/** iOS-da [KeyValueStore]: NSUserDefaults (Android-in PrefsStore-u kimi adi saxlayıcı; ad ayrıca "suite"-dir). */
class DefaultsStore(name: String) : KeyValueStore {
    private val defaults = NSUserDefaults(suiteName = "app.alfapos.$name")

    override fun get(key: String): String? = defaults.stringForKey(key)

    override fun set(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, key)
    }
}
