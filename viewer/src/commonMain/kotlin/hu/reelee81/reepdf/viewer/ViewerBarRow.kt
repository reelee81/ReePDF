package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

@Composable
internal fun ViewerBarRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val height = constraints.maxHeight
        val barWidth = constraints.maxWidth.toDp().value
        val placed = measurables.map { measurable ->
            val span = measurable.parentData as? BarSpan
            val pixels = span?.pixels(this, barWidth) ?: BarPixels(0, constraints.maxWidth)
            val placeable = measurable.measure(
                if (span?.fill == false) Constraints(maxWidth = pixels.width, maxHeight = height) else Constraints.fixed(pixels.width, height)
            )
            Triple(placeable, pixels.x, Alignment.CenterVertically.align(placeable.height, height))
        }
        layout(constraints.maxWidth, height) {
            for ((placeable, x, y) in placed) placeable.placeRelative(x, y)
        }
    }
}

@Composable
internal fun ViewerBarCell(start: Float, width: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val left = start.dp.roundToPx()
        val inner = width.dp.roundToPx()
        val height = constraints.maxHeight
        val children = measurables.map { it.measure(Constraints(maxWidth = inner, maxHeight = height)) }
        layout(constraints.maxWidth, height) {
            for (child in children) {
                child.placeRelative(
                    left + Alignment.CenterHorizontally.align(child.width, inner, layoutDirection),
                    Alignment.CenterVertically.align(child.height, height)
                )
            }
        }
    }
}

internal data class BarPixels(val x: Int, val width: Int)

internal fun Density.barPixels(left: Float, width: Float): BarPixels {
    val x = left.dp.roundToPx()
    return BarPixels(x, ((left + width).dp.roundToPx() - x).coerceAtLeast(0))
}

internal fun Modifier.barSpan(left: Float, width: Float, fill: Boolean = true): Modifier = this then BarSpanElement(left, width, fill, null)

internal fun Modifier.barSpan(fill: Boolean = true, edges: (Float) -> ClosedFloatingPointRange<Float>): Modifier =
    this then BarSpanElement(0f, 0f, fill, edges)

private class BarSpan(val left: Float, val width: Float, val fill: Boolean, val edges: ((Float) -> ClosedFloatingPointRange<Float>)?) {
    fun pixels(density: Density, barWidth: Float): BarPixels {
        val range = edges?.invoke(barWidth) ?: return density.barPixels(left, width)
        return density.barPixels(range.start, range.endInclusive - range.start)
    }
}

private data class BarSpanElement(
    val left: Float,
    val width: Float,
    val fill: Boolean,
    val edges: ((Float) -> ClosedFloatingPointRange<Float>)?
) : ModifierNodeElement<BarSpanNode>() {
    override fun create() = BarSpanNode(left, width, fill, edges)

    override fun update(node: BarSpanNode) {
        node.left = left
        node.width = width
        node.fill = fill
        node.edges = edges
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "barSpan"
        properties["left"] = left
        properties["width"] = width
        properties["fill"] = fill
        properties["edges"] = edges
    }
}

private class BarSpanNode(
    var left: Float,
    var width: Float,
    var fill: Boolean,
    var edges: ((Float) -> ClosedFloatingPointRange<Float>)?
) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = BarSpan(left, width, fill, edges)
}
