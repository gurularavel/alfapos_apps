package app.alfapos.shared.store

/** Sadə açar-dəyər saxlaycısı. `value = null` açarı silir. */
interface KeyValueStore {
    fun get(key: String): String?
    fun set(key: String, value: String?)
}

/** Yaddaşdakı saxlayıcı: testlər üçündür. */
class MemoryStore : KeyValueStore {
    private val values = mutableMapOf<String, String>()

    override fun get(key: String): String? = values[key]

    override fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}
