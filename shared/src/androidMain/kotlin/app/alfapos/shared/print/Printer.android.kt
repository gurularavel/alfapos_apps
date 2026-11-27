package app.alfapos.shared.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Kassanın Printer.print-i: sənəd şəklə çevrilir, ESC/POS baytları 9100 portuna göndərilir. Növbə ilə (bir anda bir çek). */
actual fun receiptPrinter(): DocPrinter = NetworkPrinter

private object NetworkPrinter : DocPrinter {
    override suspend fun print(address: String, doc: PrintDoc) {
        val target = PrinterAddresses.parse(address) ?: throw PrintFailed("Printer təyin olunmayıb.")
        val bytes = withContext(Dispatchers.Default) {
            val bitmap = Raster.render(doc.receipt())
            try {
                EscPos.encode(bitmap)
            } finally {
                bitmap.recycle()
            }
        }
        try {
            send(target, bytes)
        } catch (e: IOException) {
            throw PrintFailed("Printerə çatmaq olmadı (${target.first}:${target.second}): ${e.message ?: "şəbəkə xətası"}")
        }
    }

    private suspend fun send(target: Pair<String, Int>, bytes: ByteArray) = lock.withLock {
        withContext(Dispatchers.IO) {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(target.first, target.second), 4000)
                socket.soTimeout = 10000
                socket.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
            }
        }
    }

    /** Bütün printerlər üçün bir növbə (kassa kimi): eyni printerə iki çek qarışmır. */
    private val lock = Mutex()
}

/** Çekin şəkli (kassanın Receipt.render-i): monospace şrift, simvol eni = kağız eni / simvol sayı. */
internal object Raster {
    fun render(receipt: Receipt): Bitmap {
        val dots = receipt.dots
        val charWidth = dots.toFloat() / receipt.width
        val normal = paint(charWidth)
        val large = paint(charWidth * 2)
        val lineHeight = (normal.fontSpacing * 1.05f).toInt()
        val bigLineHeight = (large.fontSpacing * 1.05f).toInt()

        // Əvvəl hündürlük hesablanır
        val drawn = mutableListOf<Pair<Int, (Canvas, Int) -> Unit>>()
        for (row in receipt.rows) {
            if (row.rule) {
                drawn += lineHeight to { c, y ->
                    val p = Paint().apply { color = Color.BLACK; strokeWidth = 2f }
                    c.drawLine(0f, y + lineHeight / 2f, dots.toFloat(), y + lineHeight / 2f, p)
                }
                continue
            }
            val h = if (row.big) bigLineHeight else lineHeight
            val lines = receipt.lines(row)
            val bold = row.bold || row.big
            drawn += (h * lines.size) to { c, y ->
                val paint = if (row.big) large else normal
                paint.isFakeBoldText = bold
                lines.forEachIndexed { i, text ->
                    val x = if (row.center) (dots - paint.measureText(text)) / 2f else 0f
                    c.drawText(text, x, y + i * h - paint.fontMetrics.ascent, paint)
                }
            }
        }
        val content = drawn.sumOf { it.first } + lineHeight * 3
        val minimum = receipt.minHeightMm * 8 // 203 dpi ≈ 8 nöqtə / mm
        val bitmap = Bitmap.createBitmap(dots, maxOf(content, minimum), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        var y = 0
        drawn.forEach { (height, draw) ->
            draw(canvas, y)
            y += height
        }
        return bitmap
    }

    private fun paint(charWidth: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        typeface = Typeface.MONOSPACE
        textSize = 20f
        // Monospace şriftin bir simvolu charWidth enində olsun
        textSize = 20f * charWidth / measureText("M")
    }
}

/** Şəkil → 1 bitlik raster (GS v 0) hissələrlə: bəzi printerlərin buferi kiçikdir. Sonda 4 sətir irəli və kəsmə. */
internal object EscPos {
    fun encode(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(27, 64)) // ESC @
        out.write(byteArrayOf(27, 97, 0))
        val width = bitmap.width
        val bytesPerRow = (width + 7) / 8
        val pixels = IntArray(width)
        var y = 0
        while (y < bitmap.height) {
            val rows = minOf(128, bitmap.height - y)
            out.write(byteArrayOf(29, 118, 48, 0, (bytesPerRow % 256).toByte(), (bytesPerRow / 256).toByte(), (rows % 256).toByte(), (rows / 256).toByte()))
            for (r in 0 until rows) {
                bitmap.getPixels(pixels, 0, width, 0, y + r, width, 1)
                for (b in 0 until bytesPerRow) {
                    var value = 0
                    for (bit in 0 until 8) {
                        val x = b * 8 + bit
                        if (x < width) {
                            val c = pixels[x]
                            val gray = ((c shr 16 and 0xff) * 30 + (c shr 8 and 0xff) * 59 + (c and 0xff) * 11) / 100
                            if (gray < 128) value = value or (0x80 shr bit)
                        }
                    }
                    out.write(value)
                }
            }
            y += rows
        }
        out.write(byteArrayOf(27, 100, 4)) // 4 sətir irəli
        out.write(byteArrayOf(29, 86, 66, 0)) // kəs
        return out.toByteArray()
    }
}
