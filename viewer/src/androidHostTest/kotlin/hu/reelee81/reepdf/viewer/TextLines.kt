package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class TextLines(private val isBackwards: Boolean, private val first: Pair<Int, Int> = 0 to 0, private val last: Pair<Int, Int> = ROWS - 1 to LETTERS) {
    fun place(row: Int, letter: Int) = ViewerTextPoint((if (isBackwards) LETTERS - letter else letter) * WIDTH, row * SPACING + MIDDLE)

    fun index(point: ViewerTextPoint): Int {
        val row = ((point.y - MIDDLE) / SPACING).roundToInt().coerceIn(0, ROWS - 1)
        val side = (point.x / WIDTH).roundToInt().coerceIn(0, LETTERS)
        return row * LETTERS + if (isBackwards) LETTERS - side else side
    }

    fun word(): ViewerTextSpan {
        val from = place(1, WORD_START)
        val to = place(1, WORD_END)
        return ViewerTextSpan(from, to, highlight(from, to))
    }

    fun caret(finger: ViewerTextPoint): ViewerTextCaret {
        val row = ((finger.y - MIDDLE) / SPACING).roundToInt().coerceIn(0, ROWS - 1)
        val place = ViewerTextPoint((finger.x / WIDTH).roundToInt().coerceIn(0, LETTERS) * WIDTH, row * SPACING + MIDDLE)
        return uprightCaret(place).copy(index = index(place))
    }

    fun highlight(from: ViewerTextPoint?, to: ViewerTextPoint?): ViewerTextHighlight {
        val (start, end) = listOf(from ?: place(first.first, first.second), to ?: place(last.first, last.second)).sortedBy(::index)
        val (low, high) = listOf(start, end).map(::index)
        val rows = (0 until ROWS).filter { low < (it + 1) * LETTERS && high > it * LETTERS && low < high }
        if (rows.isEmpty()) return ViewerTextHighlight.NONE
        val sides = rows.map { row -> place(row, max(low - row * LETTERS, 0)) to place(row, min(high - row * LETTERS, LETTERS)) }
        val boxes = sides.flatMap { (first, last) -> listOf(min(first.x, last.x), first.y - HEIGHT / 2, max(first.x, last.x), first.y + HEIGHT / 2) }
        return ViewerTextHighlight(boxes.toFloatArray(), end(sides.first().first, isBackwards, start), end(sides.last().second, !isBackwards, end))
    }

    private fun end(point: ViewerTextPoint, isAhead: Boolean, anchor: ViewerTextPoint) =
        ViewerTextEnd(point, point.copy(y = point.y + HEIGHT / 2), LineDirection.RIGHT, HEIGHT, isAhead, anchor, index(anchor))

    companion object {
        const val ROWS = 3
        const val LETTERS = 40
        const val WIDTH = 10f
        const val SPACING = 20f
        const val MIDDLE = 25f
        const val WORD_START = 5
        const val WORD_END = 9
        private const val HEIGHT = 10f
    }
}
