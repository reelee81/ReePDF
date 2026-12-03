package hu.reelee81.reepdf.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView

internal fun Modifier.textFieldInView(): Modifier = this then TextFieldInView

internal fun textFieldRequest(requested: Rect, fieldHeight: Float): Rect =
    Rect(requested.left, minOf(requested.top, 0f), requested.right, maxOf(requested.bottom, fieldHeight))

private data object TextFieldInView : ModifierNodeElement<TextFieldInViewNode>() {
    override fun create() = TextFieldInViewNode()

    override fun update(node: TextFieldInViewNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "textFieldInView"
    }
}

internal class TextFieldInViewNode : Modifier.Node(), FocusPropertiesModifierNode, BringIntoViewModifierNode {
    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.focusRect = FocusProperties.UnsetFocusRect
    }

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        bringIntoView {
            if (!isAttached || !childCoordinates.isAttached) return@bringIntoView null
            val field = requireLayoutCoordinates()
            boundsProvider()
                ?.translate(field.localPositionOf(childCoordinates, Offset.Zero))
                ?.let { textFieldRequest(it, field.size.height.toFloat()) }
        }
    }
}
