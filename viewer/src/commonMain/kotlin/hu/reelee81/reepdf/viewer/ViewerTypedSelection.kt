package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.WordPunctuation
import kotlin.math.floor

internal enum class TypedPress { WAIT, TAP, MOVE, LONG, PINCH, CANCEL }

internal object ViewerTypedPress {
    fun of(elapsed: Long, longPress: Long, distance: Float, slop: Float, pressed: Boolean, fingers: Int, takenAway: Boolean): TypedPress = when {
        fingers > 1 -> TypedPress.PINCH
        takenAway -> TypedPress.CANCEL
        elapsed >= longPress -> TypedPress.LONG
        !pressed -> TypedPress.TAP
        distance > slop -> TypedPress.MOVE
        else -> TypedPress.WAIT
    }
}

internal object ViewerTypedWords {
    fun wordAt(font: ViewerTextFont, mark: ViewerMarkText, point: ViewerTextPoint): Pair<Int, Int>? {
        val local = mark.local(point) ?: return null
        val lines = ViewerTypedLayout.lines(font, mark.text)
        val line = lines[floor(-local.y / (ViewerMarkText.LINE_HEIGHT * mark.size)).toInt().coerceIn(0, lines.lastIndex)]
        val text = line.text
        val x = local.x / mark.size
        var pressed = -1
        var signEnd = 0
        var index = 0
        while (index < text.length) {
            val next = index + if (text[index].isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) 2 else 1
            if (x >= line.offsets[index] && x < line.offsets[next]) {
                pressed = index
                signEnd = next
                break
            }
            index = next
        }
        if (pressed < 0 || text[pressed].isWhitespace()) return null
        var start = pressed
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        var end = signEnd
        while (end < text.length && !text[end].isWhitespace()) end++
        var first = start
        var last = end
        while (first < last && WordPunctuation.trimmed(text[first])) first++
        while (last > first && WordPunctuation.trimmed(text[last - 1])) last--
        val word = if (first >= last || pressed < first || pressed >= last) pressed to signEnd else first to last
        return line.start + word.first to line.start + word.second
    }

    fun extended(low: Int, high: Int, caret: Int): Pair<Int, Int> = when {
        caret < low -> high to caret
        caret > high -> low to caret
        else -> low to high
    }
}
