package app.alfapos.shared.print

/**
 * Çek (kassanın print/Receipt.kt-si, şəkilsiz hissə): sətirlər simvol şəbəkəsində (80 mm — 48, 58 mm — 32 simvol).
 * Burada yalnız məzmun və sətirlərə bölünmə var; şəkil (raster) platformada çəkilir: Android-də `Raster`.
 * Printerə şəkil kimi gedir — Azərbaycan hərfləri (ə, ğ, ş) printerin kod səhifəsindən asılı olmur.
 */
class Receipt(val width: Int) {
    internal class Row(
        val text: String = "", val right: String? = null, val center: Boolean = false, val bold: Boolean = false, val big: Boolean = false,
        val rule: Boolean = false, val cells: List<String>? = null,
    )

    internal val rows = mutableListOf<Row>()
    private var center = false
    private var bold = false
    private var big = false

    /** Mətbəx çekinin minimum hündürlüyü (mm). */
    var minHeightMm = 0
        private set

    fun minHeight(mm: Int) = apply { minHeightMm = mm }
    fun center() = apply { center = true }
    fun left() = apply { center = false }
    fun bold(on: Boolean) = apply { bold = on }
    fun big(on: Boolean) = apply { big = on }

    fun line(text: String?) = apply { rows += Row(text = text.orEmpty(), center = center, bold = bold, big = big) }

    /** Uzun mətn sətirlərə bölünür (render zamanı). */
    fun wrap(text: String?) = line(text)

    /** Sol mətn və sağda dəyər (məs. "Ara cəm ....... 12.00"). */
    fun pair(left: String?, right: String?) = apply { rows += Row(text = left.orEmpty(), right = right.orEmpty(), bold = bold, big = big) }

    fun rule() = apply { rows += Row(rule = true) }

    private val columns: IntArray get() = if (width <= 32) intArrayOf(3, 7, 8) else intArrayOf(4, 9, 10)

    fun itemHeader() = apply {
        val was = bold
        bold = true
        item("Məhsul", "Say", "Qiymət", "Cəm")
        bold = was
    }

    /** Məhsul sətri: ad (uzundursa bölünür), say, tək qiymət, cəm. */
    fun item(name: String, qty: String, price: String, total: String) = apply {
        rows += Row(text = name, cells = listOf(qty, price, total), bold = bold)
    }

    /** 80 mm — 576 nöqtə, 58 mm — 384 nöqtə (203 dpi). */
    val dots: Int get() = if (width <= 32) 384 else 576

    /** Çekin mətni sətir-sətir (xətt "-" ilə): testlər və baxış üçün. */
    fun text(): List<String> = rows.flatMap { row -> if (row.rule) listOf("-".repeat(width)) else lines(row) }

    /** Sətrin simvol şəbəkəsində bölünməsi: adi mətn, cüt (sol + sağ), məhsul cədvəli. İri yazı iki dəfə enlidir. */
    internal fun lines(row: Row): List<String> {
        val chars = if (row.big) width / 2 else width
        if (row.cells != null) {
            val cols = columns
            val nameWidth = chars - cols.sum()
            val names = split(row.text, nameWidth)
            val numbers = row.cells.mapIndexed { i, cell -> cell.padStart(cols[i]) }.joinToString("")
            return names.mapIndexed { i, name -> if (i == 0) name.padEnd(nameWidth) + numbers else name }
        }
        if (row.right != null) {
            val right = row.right
            if (row.text.length + right.length + 1 <= chars) return listOf(row.text + " ".repeat(chars - row.text.length - right.length) + right)
            val lefts = split(row.text, chars)
            val last = lefts.last()
            return if (last.length + right.length + 1 <= chars) {
                lefts.dropLast(1) + (last + " ".repeat(chars - last.length - right.length) + right)
            } else {
                lefts + right.padStart(chars)
            }
        }
        return split(row.text, chars)
    }

    private fun split(text: String, chars: Int): List<String> {
        if (chars <= 0) return listOf(text)
        if (text.length <= chars) return listOf(text)
        val result = mutableListOf<String>()
        var line = StringBuilder()
        for (word in text.split(' ')) {
            var w = word
            while (w.length > chars) {
                if (line.isNotEmpty()) {
                    result += line.toString()
                    line = StringBuilder()
                }
                result += w.substring(0, chars)
                w = w.substring(chars)
            }
            if (line.isEmpty()) {
                line.append(w)
            } else if (line.length + 1 + w.length <= chars) {
                line.append(' ').append(w)
            } else {
                result += line.toString()
                line = StringBuilder(w)
            }
        }
        if (line.isNotEmpty()) result += line.toString()
        return result.ifEmpty { listOf("") }
    }
}
