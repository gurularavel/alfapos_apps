package app.alfapos.shared.print

import app.alfapos.shared.net.Sockets
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface

/** Android NetworkPrinter-in tayı: sənəd Skia ilə şəklə çevrilir, ESC/POS baytları Ktor socket ilə 9100 portuna gedir. */
actual fun receiptPrinter(): DocPrinter = IosNetworkPrinter

private object IosNetworkPrinter : DocPrinter {
    private val lock = Mutex()

    override suspend fun print(address: String, doc: PrintDoc) {
        val target = PrinterAddresses.parse(address) ?: throw PrintFailed("Printer təyin olunmayıb.")
        val bytes = withContext(Dispatchers.Default) { SkiaRaster.encode(doc.receipt()) }
        try {
            lock.withLock { send(target, bytes) }
        } catch (e: TimeoutCancellationException) {
            throw PrintFailed("Printerə çatmaq olmadı (${target.first}:${target.second}): cavab yoxdur")
        } catch (e: Exception) {
            throw PrintFailed("Printerə çatmaq olmadı (${target.first}:${target.second}): ${e.message ?: "şəbəkə xətası"}")
        }
    }

    private suspend fun send(target: Pair<String, Int>, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        val socket = withTimeout(4000) { aSocket(Sockets.selector).tcp().connect(target.first, target.second) }
        try {
            withTimeout(10000) {
                val channel = socket.openWriteChannel(autoFlush = false)
                channel.writeFully(bytes)
                channel.flushAndClose()
            }
        } finally {
            socket.close()
        }
    }
}

/** Android Raster + EscPos-un Skia variantı: eyni ölçülər (monospace, 203 dpi), 1 bitlik GS v 0 hissələri, sonda kəsmə. */
internal object SkiaRaster {
    fun encode(receipt: Receipt): ByteArray {
        val dots = receipt.dots
        val charWidth = dots.toFloat() / receipt.width
        val typeface = FontMgr.default.matchFamilyStyle("Menlo", FontStyle.NORMAL)
            ?: FontMgr.default.matchFamilyStyle("Courier", FontStyle.NORMAL)
        val normal = font(typeface, charWidth)
        val large = font(typeface, charWidth * 2)
        val lineHeight = (normal.spacing * 1.05f).toInt()
        val bigLineHeight = (large.spacing * 1.05f).toInt()

        val ink = Paint().apply { color = Color.BLACK; isAntiAlias = true }
        val rule = Paint().apply { color = Color.BLACK; strokeWidth = 2f }
        val drawn = mutableListOf<Pair<Int, (org.jetbrains.skia.Canvas, Int) -> Unit>>()
        for (row in receipt.rows) {
            if (row.rule) {
                drawn += lineHeight to { c, y -> c.drawLine(0f, y + lineHeight / 2f, dots.toFloat(), y + lineHeight / 2f, rule) }
                continue
            }
            val h = if (row.big) bigLineHeight else lineHeight
            val lines = receipt.lines(row)
            val bold = row.bold || row.big
            drawn += (h * lines.size) to { c, y ->
                val font = if (row.big) large else normal
                font.isEmboldened = bold
                lines.forEachIndexed { i, text ->
                    val x = if (row.center) (dots - font.measureTextWidth(text)) / 2f else 0f
                    c.drawString(text, x, y + i * h - font.metrics.ascent, font, ink)
                }
            }
        }
        val content = drawn.sumOf { it.first } + lineHeight * 3
        val height = maxOf(content, receipt.minHeightMm * 8)
        val surface = Surface.makeRasterN32Premul(dots, height)
        try {
            val canvas = surface.canvas
            canvas.clear(Color.WHITE)
            var y = 0
            drawn.forEach { (rowHeight, draw) ->
                draw(canvas, y)
                y += rowHeight
            }
            val gray = Bitmap()
            try {
                gray.allocPixels(ImageInfo(dots, height, ColorType.GRAY_8, ColorAlphaType.OPAQUE))
                surface.readPixels(gray, 0, 0)
                val pixels = gray.readPixels() ?: throw PrintFailed("Çekin şəkli alınmadı.")
                return escPos(pixels, dots, height, gray.rowBytes)
            } finally {
                gray.close()
            }
        } finally {
            surface.close()
        }
    }

    private fun font(typeface: org.jetbrains.skia.Typeface?, charWidth: Float): Font {
        val probe = Font(typeface, 20f)
        val size = 20f * charWidth / probe.measureTextWidth("M")
        probe.close()
        return Font(typeface, size)
    }

    private fun escPos(pixels: ByteArray, width: Int, height: Int, rowBytes: Int): ByteArray {
        val out = ArrayList<Byte>(width * height / 8 + 64)
        fun write(vararg bytes: Int) = bytes.forEach { out.add(it.toByte()) }
        write(27, 64) // ESC @
        write(27, 97, 0)
        val bytesPerRow = (width + 7) / 8
        var y = 0
        while (y < height) {
            val rows = minOf(128, height - y)
            write(29, 118, 48, 0, bytesPerRow % 256, bytesPerRow / 256, rows % 256, rows / 256)
            for (r in 0 until rows) {
                val offset = (y + r) * rowBytes
                for (b in 0 until bytesPerRow) {
                    var value = 0
                    for (bit in 0 until 8) {
                        val x = b * 8 + bit
                        if (x < width && (pixels[offset + x].toInt() and 0xff) < 128) value = value or (0x80 shr bit)
                    }
                    write(value)
                }
            }
            y += rows
        }
        write(27, 100, 4) // 4 sətir irəli
        write(29, 86, 66, 0) // kəs
        return out.toByteArray()
    }
}
