package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal class TurnedText(val degrees: Int, val isBackwards: Boolean = false) {
    private val origin = ViewerTextPoint(300f, 400f)
    val along = LineDirection.of(cos(Math.toRadians(degrees.toDouble())).toFloat(), sin(Math.toRadians(degrees.toDouble())).toFloat())
    val behindHandle = if (isBackwards) ViewerSelection.Handle.END else ViewerSelection.Handle.START
    val aheadHandle = if (isBackwards) ViewerSelection.Handle.START else ViewerSelection.Handle.END
    var besideTheLine = 0f
        private set

    fun at(ahead: Float, down: Float = 0f) = ViewerTextPoint(origin.x + along.pointX(ahead, down), origin.y + along.pointY(ahead, down))

    fun ahead(point: ViewerTextPoint): Float = along.ahead(point.x - origin.x, point.y - origin.y)

    private fun index(point: ViewerTextPoint): Int = (ahead(point) / LETTER).roundToInt() * if (isBackwards) -1 else 1

    fun word(): ViewerTextSpan {
        val (from, to) = if (isBackwards) at(WORD_END) to at(WORD_START) else at(WORD_START) to at(WORD_END)
        return ViewerTextSpan(from, to, highlight(from, to))
    }

    fun caret(finger: ViewerTextPoint): ViewerTextCaret {
        besideTheLine = max(besideTheLine, abs(along.down(finger.x - origin.x, finger.y - origin.y)))
        val letter = at(((ahead(finger) / LETTER).roundToInt() * LETTER).coerceIn(-LINE_END, LINE_END))
        return ViewerTextCaret(letter, letter, ViewerTextPoint(along.x, along.y), HEIGHT, index(letter))
    }

    fun highlight(from: ViewerTextPoint?, to: ViewerTextPoint?): ViewerTextHighlight {
        val ends = listOf(from?.let(::ahead) ?: -LINE_END, to?.let(::ahead) ?: LINE_END)
        val left = min(ends[0], ends[1])
        val right = max(ends[0], ends[1])
        val corners = listOf(at(left, -HEIGHT / 2), at(right, -HEIGHT / 2), at(right, HEIGHT / 2), at(left, HEIGHT / 2))
        val behind = ViewerTextEnd(at(left), at(left, HEIGHT / 2), along, HEIGHT, isAhead = false, at(left), index(at(left)))
        val ahead = ViewerTextEnd(at(right), at(right, HEIGHT / 2), along, HEIGHT, isAhead = true, at(right), index(at(right)))
        return ViewerTextHighlight(
            rectangles = floatArrayOf(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y }),
            start = if (isBackwards) ahead else behind,
            end = if (isBackwards) behind else ahead,
            quads = if (along.isStraight) null else corners.flatMap { listOf(it.x, it.y) }.toFloatArray()
        )
    }

    companion object {
        const val HEIGHT = 10f
        const val WORD_START = -30f
        const val WORD_END = 40f
        private const val LETTER = 5f
        private const val LINE_END = 100f

        fun all(isBackwards: Boolean = false): List<TurnedText> = listOf(0, 90, 180, 270, 30, 200).map { TurnedText(it, isBackwards) }
    }
}
