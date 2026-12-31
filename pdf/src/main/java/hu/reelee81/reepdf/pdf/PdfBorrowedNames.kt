package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import java.util.BitSet

internal class PdfBorrowedNames(private val objects: PdfSourceObjects, private val memory: PdfPartMemory) {
    private val contents = PdfRecentValues<Map<PdfName, Int>?>(MAX_KEPT_NAMES) { it?.size ?: 0 }
    private val needed = PdfRecentValues<Map<PdfName, Int>?>(MAX_KEPT_NAMES) { it?.size ?: 0 }
    private val unfinished = HashSet<Int>()
    private val askedInVain = BitSet()
    private var depth = 0
    private var compared: Extra? = null

    fun any(form: PdfSourceForm, around: PdfDictionary): Boolean {
        if (memory.needsNothing(form.number)) return false
        val known = tablesOf(resourcesOf(form))
        val offered = tablesOf(around)
        if (!offersMore(form, known, offered)) {
            if (known.sumOf { it?.keys?.size ?: 0 } > SHORT_LIST) settle(form)
            return false
        }
        if (memory.beyondLimits[form.number]) return true
        val names = neededBy(form.number) { listOf(form) } ?: return true.also { memory.beyondLimits.set(form.number) }
        return names.any { (name, bits) -> offered.indices.any { hasBit(bits, it) && offered[it]?.get(name) != null } }
    }

    private fun settle(form: PdfSourceForm) {
        if (askedInVain[form.number]) neededBy(form.number) { listOf(form) } else askedInVain.set(form.number)
    }

    private fun neededBy(number: Int, parts: () -> List<PdfSourceForm>): Map<PdfName, Int>? = needed.of(number) {
        memory.neededBy(number) ?: judged(number, parts())?.also { memory.keep(number, it) }
    }

    private fun judged(number: Int, parts: List<PdfSourceForm>): Map<PdfName, Int>? {
        unfinished += number
        return Walk().missingIn(parts).also { unfinished -= number }
    }

    private fun needsNothing(number: Int, parts: () -> List<PdfSourceForm>): Boolean =
        number > 0 && (memory.needsNothing(number) || number !in unfinished && neededBy(number, parts)?.isEmpty() == true)

    private inner class Walk {
        private val missing = HashMap<PdfName, Int>()
        private val chain = HashSet<Int>()
        private var stepsLeft = MAX_STEPS

        fun missingIn(parts: List<PdfSourceForm>): Map<PdfName, Int>? = missing.takeIf { follows(parts, emptyList()) }

        private fun follows(parts: List<PdfSourceForm>, known: List<List<PdfDictionary?>>): Boolean {
            val (bare, others) = parts.filter { it.number !in chain }.partition { resourcesOf(it) == null }
            return (bare.isEmpty() || reads(bare, known)) && others.all { reads(listOf(it), known + listOf(tablesOf(resourcesOf(it)))) }
        }

        private fun reads(parts: List<PdfSourceForm>, known: List<List<PdfDictionary?>>): Boolean {
            if (stepsLeft-- == 0 || depth == MAX_DEPTH || parts.size > MAX_STEPS) return false
            val names = HashMap<PdfName, Int>()
            for (part in parts) for ((name, bits) in contents.of(part.number) { usedIn(part.number) } ?: return false) names.merge(name, bits, Int::or)
            if (names.isEmpty()) return true
            val numbers = parts.mapTo(HashSet()) { it.number }
            chain += numbers
            depth++
            val areResolved = names.all { (name, bits) -> resolves(name, bits, known) }
            depth--
            chain -= numbers
            return areResolved
        }

        private fun resolves(name: PdfName, bits: Int, known: List<List<PdfDictionary?>>): Boolean {
            var left = 0
            for (index in PdfFormKeys.CATEGORIES.indices) {
                if (!hasBit(bits, index)) continue
                val value = known.asReversed().firstNotNullOfOrNull { it[index]?.get(name) }
                if (value == null) left = left or (1 shl index) else if (!isDone(PdfFormKeys.CATEGORIES[index], value, known)) return false
            }
            if (left != 0) missing.merge(name, left, Int::or)
            return true
        }

        private fun isDone(category: PdfName, value: PdfObject, known: List<List<PdfDictionary?>>): Boolean {
            if (category !in HOLDING_PARTS) return true
            val parts = { partsOf(category, value) }
            return needsNothing(numberOf(value), parts) || follows(parts(), known)
        }
    }

    private fun usedIn(part: Int): Map<PdfName, Int>? = objects.contentInPassing(part, MAX_USED_BYTES)?.let(PdfContentRules::names)

    private inner class Extra(private val known: List<PdfDictionary?>, private val offered: List<PdfDictionary?>) {
        private var first = NONE
        private var second = NONE

        init {
            for (index in offered.indices) offered[index]?.takeIf { it !== known[index] }?.let { compare(it, known[index]) }
        }

        fun isOf(known: List<PdfDictionary?>, offered: List<PdfDictionary?>): Boolean =
            offered.indices.all { this.known[it] === known[it] && this.offered[it] === offered[it] }

        fun isMoreThan(form: Int): Boolean = second != NONE || first != NONE && first != form

        private fun compare(list: PdfDictionary, known: PdfDictionary?) {
            for (name in list.keys) {
                if (second != NONE) return
                if (known?.get(name) != null) continue
                val number = numberOf(list[name])
                if (first == NONE) first = number else if (number != first) second = number
            }
        }
    }

    private fun offersMore(form: PdfSourceForm, known: List<PdfDictionary?>, offered: List<PdfDictionary?>): Boolean {
        val extra = compared?.takeIf { it.isOf(known, offered) } ?: Extra(known, offered).also { compared = it }
        return extra.isMoreThan(form.number)
    }

    private fun partsOf(category: PdfName, value: PdfObject): List<PdfSourceForm> = when (category) {
        PdfFormKeys.X_OBJECT -> listOfNotNull(objects.form(value))
        PdfFormKeys.PATTERN -> listOfNotNull(objects.stream(value))
        PdfFormKeys.GRAPHICS_STATE -> listOfNotNull(PdfFormKeys.maskOf(value, objects))
        PdfFormKeys.FONT -> glyphsOf(objects.dictionary(value))
        else -> emptyList()
    }

    private fun glyphsOf(font: PdfDictionary?): List<PdfSourceForm> {
        val glyphs = objects.dictionary(font?.get(PdfFormKeys.GLYPHS))
        if (glyphs == null || objects.dictionary(font?.get(PdfFormKeys.RESOURCES)) != null) return emptyList()
        return glyphs.keys.mapNotNull { objects.stream(glyphs[it]) }
    }

    private fun resourcesOf(part: PdfSourceForm): PdfDictionary? = objects.dictionary(part.dictionary[PdfFormKeys.RESOURCES])

    private fun tablesOf(resources: PdfDictionary?): List<PdfDictionary?> = PdfFormKeys.CATEGORIES.map { objects.dictionary(resources?.get(it)) }

    private fun hasBit(bits: Int, index: Int): Boolean = bits shr index and 1 == 1

    private fun numberOf(value: PdfObject?): Int = (value as? PdfIndirectReference)?.objNumber ?: 0

    private companion object {
        const val MAX_USED_BYTES = 16 * 1024 * 1024
        const val MAX_KEPT_NAMES = 16 * 1024
        const val SHORT_LIST = 100
        const val NONE = -1
        const val MAX_STEPS = 1000
        const val MAX_DEPTH = 128
        val HOLDING_PARTS = setOf(PdfFormKeys.X_OBJECT, PdfFormKeys.PATTERN, PdfFormKeys.GRAPHICS_STATE, PdfFormKeys.FONT)
    }
}
