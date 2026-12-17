package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize

internal class FakeCoordinates(override val size: IntSize = IntSize.Zero, var top: Float = 0f) : LayoutCoordinates {
    override val providedAlignmentLines: Set<AlignmentLine> = emptySet()
    override val parentLayoutCoordinates: LayoutCoordinates? = null
    override val parentCoordinates: LayoutCoordinates? = null
    override var isAttached = true

    override fun windowToLocal(relativeToWindow: Offset): Offset = Offset(relativeToWindow.x, relativeToWindow.y - top)

    override fun localToWindow(relativeToLocal: Offset): Offset = Offset(relativeToLocal.x, relativeToLocal.y + top)

    override fun localToRoot(relativeToLocal: Offset): Offset = relativeToLocal

    override fun localPositionOf(sourceCoordinates: LayoutCoordinates, relativeToSource: Offset): Offset =
        Offset(relativeToSource.x, relativeToSource.y + (sourceCoordinates as FakeCoordinates).top - top)

    override fun localBoundingBoxOf(sourceCoordinates: LayoutCoordinates, clipBounds: Boolean): Rect = Rect.Zero

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified
}
