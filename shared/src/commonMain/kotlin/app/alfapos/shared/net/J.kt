package app.alfapos.shared.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Serverin JSON-u (kassanın data/Json.kt-dəki J sinfinin platformasız nüsxəsi): olmayan açar xəta vermir,
 * boş dəyər qaytarır. Pul "12.50" və ya 12.5 gələ bilər — cents həmişə qəpikdir.
 * BigDecimal ümumi kodda yoxdur: `decimal` əvəzinə `double` / `cents` istifadə olunur.
 */
class J(val element: JsonElement?) {
    operator fun get(key: String): J = J((element as? JsonObject)?.get(key))

    operator fun get(index: Int): J = J((element as? JsonArray)?.getOrNull(index))

    val isNull: Boolean get() = element == null || element is JsonNull

    fun has(key: String): Boolean {
        val value = (element as? JsonObject)?.get(key)
        return value != null && value !is JsonNull && !(value is JsonPrimitive && value.isString && value.content.isEmpty())
    }

    val str: String?
        get() = when (val e = element) {
            null, is JsonNull -> null
            is JsonPrimitive -> e.contentOrNull
            else -> e.toString()
        }

    val bool: Boolean
        get() = when (val e = element) {
            is JsonPrimitive -> e.booleanOrNull ?: (e.contentOrNull?.let { it == "1" || it.equals("true", true) } ?: false)
            else -> false
        }

    val double: Double get() = str?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0

    val long: Long get() = Num.scaled(str, 0)

    val longOrNull: Long? get() = if (isNull || str.isNullOrBlank()) null else long

    /** Pul qəpiklə: "12.50" → 1250. */
    val cents: Long get() = Num.scaled(str, 2)

    val centsOrNull: Long? get() = if (isNull || str.isNullOrBlank()) null else cents

    val items: List<J>
        get() = when (val e = element) {
            is JsonArray -> e.map { J(it) }
            is JsonObject -> e.values.map { J(it) }
            else -> emptyList()
        }

    val keys: List<String> get() = (element as? JsonObject)?.keys?.toList() ?: emptyList()

    override fun toString(): String = element?.toString() ?: "null"

    companion object {
        val EMPTY = J(null)

        private val parser = Json { ignoreUnknownKeys = true; isLenient = true }

        fun parse(text: String): J = J(if (text.isBlank()) null else parser.parseToJsonElement(text))

        /** Map / List / String / Number / Boolean / null → JSON (serverə gedən sorğu). */
        fun of(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is JsonElement -> value
            is J -> value.element ?: JsonNull
            is String -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to of(v) })
            is Iterable<*> -> JsonArray(value.map { of(it) })
            is Array<*> -> JsonArray(value.map { of(it) })
            is LongArray -> JsonArray(value.map { JsonPrimitive(it) })
            is IntArray -> JsonArray(value.map { JsonPrimitive(it) })
            else -> JsonPrimitive(value.toString())
        }

        fun stringify(value: Any?): String = of(value).toString()
    }
}

/** Platformasız rəqəm oxunuşu: HALF_UP (yarım həddə sıfırdan uzaq), kassadakı BigDecimal kimi. */
internal object Num {
    private val plain = Regex("^([+-]?)(\\d*)(?:\\.(\\d*))?$")

    /** Mətni `scale` onluq mövqe sürüşdürüb tam ədədə yuvarlaqlayır. */
    fun scaled(text: String?, scale: Int): Long {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return 0
        val m = plain.matchEntire(t)
        if (m == null || (m.groupValues[2].isEmpty() && m.groupValues[3].isEmpty())) {
            val d = t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return 0
            var f = 1.0
            repeat(scale) { f *= 10 }
            return (abs(d) * f).roundToLong() * (if (d < 0) -1 else 1)
        }
        val negative = m.groupValues[1] == "-"
        val whole = m.groupValues[2].ifEmpty { "0" }
        val padded = m.groupValues[3].padEnd(scale + 1, '0')
        val digits = (whole + padded.substring(0, scale)).trimStart('0').ifEmpty { "0" }
        var result = digits.toLong()
        if (padded[scale] >= '5') result += 1
        return if (negative) -result else result
    }
}

object Money {
    fun format(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val a = abs(cents)
        return sign + (a / 100).toString() + "." + (a % 100).toString().padStart(2, '0')
    }

    /** "12,5" / "12.50" → 1250; yanlışdırsa null. */
    fun parse(text: String): Long? {
        val t = text.trim().replace(',', '.')
        if (t.toDoubleOrNull()?.isFinite() != true) return null
        return Num.scaled(t, 2)
    }
}
