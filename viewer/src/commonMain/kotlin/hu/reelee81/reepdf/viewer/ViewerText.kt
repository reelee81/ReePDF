package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Rect
import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.max
import kotlin.math.min

data class ViewerTextPoint(val x: Float, val y: Float)

data class ViewerTextCaret(val point: ViewerTextPoint, val middle: ViewerTextPoint, val along: ViewerTextPoint, val lineHeight: Float, val index: Int)

class ViewerTextSpan(val from: ViewerTextPoint, val to: ViewerTextPoint, val highlight: ViewerTextHighlight)

class ViewerTextEnd(
    val point: ViewerTextPoint,
    val corner: ViewerTextPoint,
    val along: LineDirection,
    val height: Float,
    val isAhead: Boolean,
    val anchor: ViewerTextPoint,
    val index: Int
)

class ViewerTextHighlight(val rectangles: FloatArray, val start: ViewerTextEnd?, val end: ViewerTextEnd?, val quads: FloatArray? = null) {
    val corners: FloatArray
        get() = quads ?: ViewerTextRectangles.corners(rectangles)

    companion object {
        val NONE = ViewerTextHighlight(FloatArray(0), null, null)
    }
}

class ViewerTextHits(val rectangles: FloatArray, val starts: IntArray, val quads: FloatArray? = null) {
    init {
        require(starts.isNotEmpty() && starts.first() == 0 && starts.last() * RECT_SIZE == rectangles.size) {
            "Hit starts do not match the rectangles"
        }
    }

    val count: Int
        get() = starts.size - 1

    fun bounds(hit: Int): Rect = ViewerTextRectangles.bounds(rectangles, starts[hit], starts[hit + 1])

    companion object {
        const val RECT_SIZE = 4
        val NONE = ViewerTextHits(FloatArray(0), intArrayOf(0))
    }
}

class ViewerTextHandle(val page: Int, val x: Float, val y: Float, val lineHeight: Float, val along: LineDirection, val isAhead: Boolean)

object ViewerTextRectangles {
    const val QUAD_SIZE = 8

    fun count(rectangles: FloatArray): Int = rectangles.size / ViewerTextHits.RECT_SIZE

    fun rect(rectangles: FloatArray, index: Int): Rect {
        val offset = index * ViewerTextHits.RECT_SIZE
        return Rect(rectangles[offset], rectangles[offset + 1], rectangles[offset + 2], rectangles[offset + 3])
    }

    fun corners(rectangles: FloatArray): FloatArray {
        val corners = FloatArray(count(rectangles) * QUAD_SIZE)
        for (index in 0 until count(rectangles)) {
            val rect = rect(rectangles, index)
            floatArrayOf(rect.left, rect.top, rect.right, rect.top, rect.right, rect.bottom, rect.left, rect.bottom).copyInto(corners, index * QUAD_SIZE)
        }
        return corners
    }

    fun bounds(rectangles: FloatArray, from: Int, until: Int): Rect {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (index in from until until) {
            val rect = rect(rectangles, index)
            left = min(left, rect.left)
            top = min(top, rect.top)
            right = max(right, rect.right)
            bottom = max(bottom, rect.bottom)
        }
        return if (from < until) Rect(left, top, right, bottom) else Rect.Zero
    }
}
