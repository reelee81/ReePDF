package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfObject
import java.util.BitSet
import kotlin.math.max
import kotlin.math.min

internal class PdfListedForms(private val objects: PdfSourceObjects, private val mostWaiting: Int = MAX_WAITING, private val isSought: (lists: PdfDictionary) -> Boolean = { false }) {
    private class Step(val place: Int, val order: Int, val ways: IntArray) {
        var next = 0
        var earliest = order
        var isLeading = false
    }

    private var marks = IntArray(FIRST_PLACES)
    private val returning = BitSet()
    private val leading = BitSet()
    private var count = 0
    private var hasGivenUp = false
    private var hasFound = false

    fun isInCircle(part: Int): Boolean {
        settle(part * KINDS)
        return hasGivenUp || returning[part * KINDS]
    }

    fun leadsToSought(value: PdfObject): Boolean {
        hasFound = false
        val ways = ArrayList<Int>().also { add(value, PART, it) }
        return hasFound || ways.any(::isLeading)
    }

    private fun isLeading(place: Int): Boolean {
        settle(place)
        return hasGivenUp || leading[place]
    }

    private fun settle(place: Int) {
        if (!hasGivenUp && markOf(place) == 0) hasGivenUp = !Walk().isFinishedFrom(place)
    }

    private inner class Walk {
        private val steps = ArrayList<Step>()
        private val open = ArrayList<Int>()
        private var waiting = 0

        fun isFinishedFrom(place: Int): Boolean {
            enter(place)
            while (steps.isNotEmpty() && waiting <= mostWaiting) goOn(steps.last())
            return steps.isEmpty()
        }

        private fun enter(place: Int) {
            if (objects.value(PdfIndirectReference(place / KINDS)) !is PdfDictionary) return
            hasFound = false
            val step = Step(place, ++count, waysFrom(place)).also { it.isLeading = hasFound }
            mark(place, step.order)
            steps += step
            open += place
            waiting += step.ways.size
        }

        private fun goOn(step: Step) {
            if (step.next == step.ways.size) return leave(step)
            val place = step.ways[step.next++]
            val mark = markOf(place)
            if (mark == 0) enter(place) else if (mark > 0) step.earliest = min(step.earliest, mark) else if (leading[place]) step.isLeading = true
            if (place == step.place) returning.set(place)
        }

        private fun leave(step: Step) {
            steps.removeAt(steps.size - 1)
            waiting -= step.ways.size
            steps.lastOrNull()?.let {
                it.earliest = min(it.earliest, step.earliest)
                it.isLeading = it.isLeading || step.isLeading
            }
            if (step.earliest < step.order) return
            val isCircle = open.last() != step.place
            do {
                val place = open.removeAt(open.size - 1)
                mark(place, DONE)
                if (isCircle) returning.set(place)
                if (step.isLeading) leading.set(place)
            } while (place != step.place)
        }
    }

    private fun waysFrom(place: Int): IntArray {
        val reference = PdfIndirectReference(place / KINDS)
        val ways = ArrayList<Int>()
        val stream = objects.stream(reference)
        when {
            stream == null || place % KINDS != PART -> (objects.value(reference) as? PdfDictionary)?.let { addAll(it, place % KINDS, ways) }
            stream.number == reference.objNumber -> add(stream.dictionary[PdfFormKeys.RESOURCES], LIST, ways)
            else -> ways += stream.number * KINDS
        }
        return ways.toIntArray()
    }

    private fun add(value: PdfObject?, kind: Int, ways: MutableList<Int>) {
        if (value is PdfIndirectReference) ways += value.objNumber * KINDS + kind else if (value is PdfDictionary) addAll(value, kind, ways)
    }

    private fun addAll(within: PdfDictionary, kind: Int, ways: MutableList<Int>) {
        when (kind) {
            LIST -> {
                hasFound = hasFound || isSought(within)
                for (category in HOLDING_PARTS) add(within[category], NAMES, ways)
            }
            NAMES -> for (name in within.keys) add(within[name], PART, ways)
            else -> if (within[PdfFormKeys.GLYPHS] != null) add(within[PdfFormKeys.RESOURCES], LIST, ways) else PdfFormKeys.maskOf(within, objects)?.let { ways += it.number * KINDS }
        }
    }

    private fun markOf(place: Int): Int = if (place < marks.size) marks[place] else 0

    private fun mark(place: Int, mark: Int) {
        if (place >= marks.size) marks = marks.copyOf(max(place + 1, min(marks.size * 2, objects.count * KINDS)))
        marks[place] = mark
    }

    private companion object {
        const val PART = 0
        const val LIST = 1
        const val NAMES = 2
        const val KINDS = 3
        const val FIRST_PLACES = 1024
        const val DONE = -1
        const val MAX_WAITING = 4 * 1024 * 1024
        val HOLDING_PARTS = listOf(PdfFormKeys.X_OBJECT, PdfFormKeys.PATTERN, PdfFormKeys.GRAPHICS_STATE, PdfFormKeys.FONT)
    }
}
