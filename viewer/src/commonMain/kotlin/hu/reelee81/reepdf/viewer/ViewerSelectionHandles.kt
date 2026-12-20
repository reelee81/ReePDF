package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

internal class ViewerHandleGrab(val handle: ViewerSelection.Handle, val place: ViewerHandlePlace, val lineHeight: Float) {
    fun line(corner: Offset = place.corner): Offset = place.movedTo(corner).at(0f, -lineHeight / 2)
}

internal object ViewerSelectionHandles {
    val RADIUS = 12.dp
    val TOUCH_SLOP = 12.dp
    val WINDOW_SIDE = 40.dp
    private val SQUARE_DIAGONAL = sqrt(2f)

    fun grab(state: ViewerState, kind: ViewerSelection.Handle): ViewerHandleGrab? {
        val view = state.viewport ?: return null
        val handle = state.selection.handleOf(kind) ?: return null
        val place = state.placeOf(handle) ?: return null
        return ViewerHandleGrab(kind, place, handle.lineHeight * view.zoom)
    }

    fun nearest(
        position: Offset,
        radius: Float,
        slop: Float,
        caretSide: Float,
        placeOf: (ViewerSelection.Handle) -> ViewerHandlePlace?
    ): ViewerSelection.Handle? {
        var best: ViewerSelection.Handle? = null
        var bestDistance = Float.MAX_VALUE
        for (kind in ViewerSelection.Handle.entries) {
            val place = placeOf(kind) ?: continue
            val distance = (position - center(place, radius)).getDistance()
            val reached = if (place.hangs == ViewerHandleHang.UNDER) isUnderCaret(place.local(position), caretSide) else distance <= radius + slop
            if (reached && distance < bestDistance) {
                best = kind
                bestDistance = distance
            }
        }
        return best
    }

    private fun isUnderCaret(place: Offset, side: Float): Boolean = abs(place.x) <= side / 2 && place.y in 0f..side

    fun center(place: ViewerHandlePlace, radius: Float): Offset = when (place.hangs) {
        ViewerHandleHang.BEHIND -> place.at(-radius, radius)
        ViewerHandleHang.UNDER -> place.at(0f, caretRadius(radius) * SQUARE_DIAGONAL)
        ViewerHandleHang.AHEAD -> place.at(radius, radius)
    }

    fun reach(along: LineDirection, hangs: ViewerHandleHang, radius: Float): ViewerHandleReach {
        val center = center(ViewerHandlePlace(Offset.Zero, along, hangs), radius).y
        val round = if (hangs == ViewerHandleHang.UNDER) caretRadius(radius) else radius
        return ViewerHandleReach(above = max(0f, round - center), below = max(0f, center + round))
    }

    fun lift(place: ViewerHandlePlace, line: Offset, radius: Float): Float = max(0f, line.y - center(place, radius).y)

    fun windowCorner(place: ViewerHandlePlace, side: Float): Offset {
        val start = when (place.hangs) {
            ViewerHandleHang.BEHIND -> -side
            ViewerHandleHang.UNDER -> -side / 2
            ViewerHandleHang.AHEAD -> 0f
        }
        val corners = listOf(place.at(start, 0f), place.at(start + side, 0f), place.at(start, side), place.at(start + side, side))
        return Offset(corners.minOf { it.x }, corners.minOf { it.y })
    }

    fun windowSide(along: LineDirection, side: Float): Float = side * (abs(along.x) + abs(along.y))

    fun DrawScope.drawHandles(state: ViewerState, radius: Float, color: Color) {
        for (kind in ViewerSelection.Handle.entries) state.handlePlace(kind)?.let { drawHandle(it, radius, color) }
    }

    fun DrawScope.drawHandle(place: ViewerHandlePlace, radius: Float, color: Color) {
        val turn = place.along.degrees
        if (turn == 0f) {
            drawLevel(place.corner, place.hangs, radius, color)
        } else {
            rotate(turn, place.corner) { drawLevel(place.corner, place.hangs, radius, color) }
        }
    }

    private fun DrawScope.drawLevel(corner: Offset, hangs: ViewerHandleHang, radius: Float, color: Color) {
        val center = center(ViewerHandlePlace(corner, LineDirection.RIGHT, hangs), radius)
        if (hangs == ViewerHandleHang.UNDER) {
            val round = caretRadius(radius)
            drawCircle(color, round, center)
            rotate(45f, corner) { drawRect(color, corner, Size(round, round)) }
            return
        }
        drawCircle(color, radius, center)
        val left = if (hangs == ViewerHandleHang.BEHIND) corner.x - radius else corner.x
        drawRect(color, Offset(left, corner.y), Size(radius, radius))
    }

    private fun caretRadius(radius: Float): Float = radius * 2 / (1 + SQUARE_DIAGONAL)
}
