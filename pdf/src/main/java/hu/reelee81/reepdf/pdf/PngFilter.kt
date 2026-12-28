package hu.reelee81.reepdf.pdf

import java.io.IOException
import kotlin.math.abs

internal object PngFilter {
    const val NONE = 0
    const val LEFT = 1
    const val ABOVE = 2
    const val AVERAGE = 3
    const val NEAREST = 4

    fun undo(filter: Int, row: ByteArray, above: ByteArray, step: Int) =
        guess(filter, row, above, step) { at, guess -> row[at] = (row[at] + guess).toByte() }

    fun apply(filter: Int, row: ByteArray, above: ByteArray, step: Int, target: ByteArray) =
        guess(filter, row, above, step) { at, guess -> target[at] = (row[at] - guess).toByte() }

    private inline fun guess(filter: Int, row: ByteArray, above: ByteArray, step: Int, use: (at: Int, guess: Int) -> Unit) {
        when (filter) {
            NONE -> for (at in row.indices) use(at, 0)
            LEFT -> for (at in row.indices) use(at, if (at < step) 0 else row[at - step].toInt())
            ABOVE -> for (at in row.indices) use(at, above[at].toInt())
            AVERAGE -> for (at in row.indices) {
                val left = if (at < step) 0 else row[at - step].toInt() and 0xFF
                use(at, (left + (above[at].toInt() and 0xFF)) / 2)
            }
            NEAREST -> for (at in row.indices) {
                val up = above[at].toInt() and 0xFF
                val left = if (at < step) 0 else row[at - step].toInt() and 0xFF
                val corner = if (at < step) 0 else above[at - step].toInt() and 0xFF
                val toLeft = abs(up - corner)
                val toUp = abs(left - corner)
                val toCorner = abs(left + up - 2 * corner)
                use(at, if (toLeft <= toUp && toLeft <= toCorner) left else if (toUp <= toCorner) up else corner)
            }
            else -> throw IOException("Unknown filter")
        }
    }
}
