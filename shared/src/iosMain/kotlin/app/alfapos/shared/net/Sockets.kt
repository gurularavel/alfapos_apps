package app.alfapos.shared.net

import io.ktor.network.selector.SelectorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** Printer çapı və axtarışı üçün bir SelectorManager (axtarışda 254 ünvan yoxlanır, hər biri üçün yenisi yaradılmır). */
internal object Sockets {
    val selector: SelectorManager by lazy { SelectorManager(Dispatchers.IO) }
}
