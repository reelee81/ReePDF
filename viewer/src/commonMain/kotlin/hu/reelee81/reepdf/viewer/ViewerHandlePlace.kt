package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import hu.reelee81.reepdf.core.LineDirection

internal enum class ViewerHandleHang {
    BEHIND, UNDER, AHEAD;

    companion object {
        fun of(kind: ViewerSelection.Handle): ViewerHandleHang = when (kind) {
            ViewerSelection.Handle.START -> BEHIND
            ViewerSelection.Handle.END -> AHEAD
            ViewerSelection.Handle.CARET -> UNDER
        }
    }
}

internal class ViewerHandlePlace(val corner: Offset, val along: LineDirection, val hangs: ViewerHandleHang) {
    fun at(ahead: Float, down: Float): Offset = corner + Offset(along.pointX(ahead, down), along.pointY(ahead, down))

    fun local(point: Offset): Offset {
        val away = point - corner
        return Offset(along.ahead(away.x, away.y), along.down(away.x, away.y))
    }

    fun movedTo(corner: Offset) = ViewerHandlePlace(corner, along, hangs)

    companion object {
        fun under(top: Offset, bottom: Offset, kind: ViewerSelection.Handle) =
            ViewerHandlePlace(bottom, LineDirection.of(bottom.y - top.y, top.x - bottom.x), ViewerHandleHang.of(kind))
    }
}

internal class ViewerHandleReach(val above: Float, val below: Float) {
    companion object {
        val NONE = ViewerHandleReach(0f, 0f)
    }
}
