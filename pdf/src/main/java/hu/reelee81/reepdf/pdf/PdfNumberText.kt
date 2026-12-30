package hu.reelee81.reepdf.pdf

import kotlin.math.abs
import kotlin.math.roundToLong

internal object PdfNumberText {
    private const val PRECISE = 6

    fun of(vararg values: Double, decimals: Int = PRECISE): String = StringBuilder().apply {
        for (value in values) number(value, decimals).append(' ')
    }.toString()

    fun StringBuilder.number(value: Double, decimals: Int): StringBuilder {
        var factor = 1L
        repeat(decimals) { factor *= 10 }
        val scaled = (value * factor).roundToLong()
        if (scaled == 0L) return append('0')
        if (scaled < 0) append('-')
        val magnitude = abs(scaled)
        append(magnitude / factor)
        var fraction = magnitude % factor
        if (fraction != 0L) {
            var digits = decimals
            while (fraction % 10 == 0L) {
                fraction /= 10
                digits--
            }
            append('.')
            val text = fraction.toString()
            repeat(digits - text.length) { append('0') }
            append(text)
        }
        return this
    }
}
