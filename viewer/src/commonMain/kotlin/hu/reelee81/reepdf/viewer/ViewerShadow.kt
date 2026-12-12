package hu.reelee81.reepdf.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawModifierNode
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import kotlin.math.ceil

internal fun Modifier.viewerShadow(shape: Shape, shadow: Shadow = ViewerShadow.SOFT): Modifier = this then ViewerShadowElement(shape, shadow)

internal object ViewerShadow {
    val SOFT = Shadow(radius = 2.6.dp, offset = DpOffset(0.dp, 1.4.dp), alpha = 0.2f)
    val WIDE = Shadow(radius = 8.dp, offset = DpOffset(0.dp, 2.dp), alpha = 0.23f)

    fun room(shadow: Shadow, density: Density): Float = with(density) { ceil(shadow.radius.toPx() * 2 + shadow.offset.y.toPx()) }
}

private data class ViewerShadowElement(val shape: Shape, val shadow: Shadow) : ModifierNodeElement<ViewerShadowNode>() {
    override fun create() = ViewerShadowNode(shape, shadow)

    override fun update(node: ViewerShadowNode) = node.update(shape, shadow)

    override fun InspectorInfo.inspectableProperties() {
        name = "viewerShadow"
        properties["shape"] = shape
        properties["shadow"] = shadow
    }
}

private class ViewerShadowNode(private var shape: Shape, private var shadow: Shadow) : DelegatingNode() {
    private val drawing = delegate(CacheDrawModifierNode { shadowBehind(shape, shadow) })

    fun update(shape: Shape, shadow: Shadow) {
        this.shape = shape
        this.shadow = shadow
        drawing.invalidateDrawCache()
    }
}

private fun CacheDrawScope.shadowBehind(shape: Shape, shadow: Shadow): DrawResult {
    val room = ViewerShadow.room(shadow, this)
    val area = Size(size.width + room * 2, size.height + room * 2)
    val painter = DropShadowPainter(RoomyShape(shape, room), shadow)
    val image = obtainGraphicsLayer()
    image.record(size = area.toIntSize()) { with(painter) { draw(area) } }
    return onDrawBehind { translate(-room, -room) { drawLayer(image) } }
}

private class RoomyShape(private val shape: Shape, private val room: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val outline = shape.createOutline(Size(size.width - room * 2, size.height - room * 2), layoutDirection, density)
        val path = Path().apply {
            addOutline(outline)
            translate(Offset(room, room))
        }
        return Outline.Generic(path)
    }
}
