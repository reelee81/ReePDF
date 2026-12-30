package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference

internal class PdfListedForms(private val objects: PdfSourceObjects) {
    private val lists = PdfRecentValues<List<Int>?>(MAX_KEPT_FORMS) { it?.size ?: 0 }

    fun leadBack(form: Int, chain: Set<Int>): Boolean {
        val visited = HashSet<Int>()
        var level = listOfNotNull(listIn(form))
        repeat(MAX_LEVELS) {
            val next = ArrayList<List<Int>>()
            for (number in level.flatten()) {
                if (number in chain) return true
                if (!visited.add(number)) continue
                if (visited.size > MAX_FORMS) return true
                listIn(number)?.let(next::add)
            }
            if (next.isEmpty()) return false
            level = next
        }
        return true
    }

    private fun listIn(form: Int): List<Int>? = lists.of(form) {
        val resources = objects.form(PdfIndirectReference(form))?.let { objects.dictionary(it.dictionary[PdfFormKeys.RESOURCES]) }
        resources?.let { formsIn(objects.dictionary(it[PdfFormKeys.X_OBJECT]) ?: PdfDictionary()) }
    }

    private fun formsIn(list: PdfDictionary): List<Int> =
        list.keys.asSequence().mapNotNull { objects.form(list[it])?.number }.distinct().take(MAX_FORMS + 1).toList()

    private companion object {
        const val MAX_LEVELS = 16
        const val MAX_FORMS = 256
        const val MAX_KEPT_FORMS = 128 * 1024
    }
}
