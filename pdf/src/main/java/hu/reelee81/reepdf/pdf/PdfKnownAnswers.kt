package hu.reelee81.reepdf.pdf

import java.util.BitSet

internal class PdfKnownAnswers {
    private val known = BitSet()
    private val positive = BitSet()

    fun of(number: Int, answer: () -> Boolean): Boolean {
        if (!known[number]) keep(number, answer())
        return positive[number]
    }

    fun keep(number: Int, isPositive: Boolean) {
        known.set(number)
        positive.set(number, isPositive)
    }
}
