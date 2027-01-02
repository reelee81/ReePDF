package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNull
import hu.reelee81.reepdf.core.PdfObject

internal class PdfStreamFilter private constructor(val isPacked: Boolean, val entries: PdfDictionary? = null, val isLocked: Boolean = false) {
    companion object {
        val KEPT = PdfStreamFilter(isPacked = true)
        val NONE = PdfStreamFilter(isPacked = false)

        private val FILTER = PdfName("Filter")
        private val PARAMETERS = PdfName("DecodeParms")
        private val NAME = PdfName("Name")
        private val CRYPT = PdfName("Crypt")
        private val PICTURE = PdfName("JPXDecode")
        private val OPEN = setOf(null, PdfNull, PdfName("Identity"))

        fun of(stream: PdfDictionary, resolved: (PdfObject?) -> PdfObject?): PdfStreamFilter {
            val names = when (val filter = resolved(stream[FILTER])) {
                is PdfName -> listOf(filter)
                is PdfArray -> filter.map(resolved)
                else -> return NONE
            }
            if (CRYPT !in names) return KEPT
            val parameters = resolved(stream[PARAMETERS])
            fun parametersOf(index: Int): PdfObject? = if (parameters is PdfArray) parameters.elementAtOrNull(index) else parameters.takeIf { index == 0 }
            fun isOpen(index: Int) = resolved((resolved(parametersOf(index)) as? PdfDictionary)?.get(NAME)) in OPEN

            val (locks, others) = names.indices.partition { names[it] == CRYPT }
            if (locks.all(::isOpen)) return packed(others.map { names[it] }, others.map(::parametersOf), isLocked = false)
            return packed(names.takeLast(1).filter { it == PICTURE }, emptyList(), isLocked = true)
        }

        private fun packed(names: List<PdfObject?>, parameters: List<PdfObject?>, isLocked: Boolean): PdfStreamFilter {
            if (names.isEmpty()) return PdfStreamFilter(isPacked = false, isLocked = isLocked)
            val entries = PdfDictionary()
            entries.put(FILTER, arrayOf(names))
            if (parameters.any { it != null && it != PdfNull }) entries.put(PARAMETERS, arrayOf(parameters))
            return PdfStreamFilter(isPacked = true, entries, isLocked)
        }

        private fun arrayOf(items: List<PdfObject?>) = PdfArray(items.map { it ?: PdfNull })
    }
}
