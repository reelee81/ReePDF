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

internal interface TextFieldReveal {
    val pending: Float
    fun reveal()
}

internal fun Modifier.textFieldInView(reveal: TextFieldReveal? = null): Modifier = this then TextFieldInView(reveal)

internal fun textFieldRequest(requested: Rect, fieldHeight: Float): Rect =
    Rect(requested.left, minOf(requested.top, 0f), requested.right, maxOf(requested.bottom, fieldHeight))

private data class TextFieldInView(val reveal: TextFieldReveal?) : ModifierNodeElement<TextFieldInViewNode>() {
    override fun create() = TextFieldInViewNode(reveal)

    override fun update(node: TextFieldInViewNode) {
        node.reveal = reveal
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "textFieldInView"
        properties["reveal"] = reveal
    }
}

internal open class TextFieldInViewNode(var reveal: TextFieldReveal? = null) :
    Modifier.Node(), FocusPropertiesModifierNode, BringIntoViewModifierNode {
    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.focusRect = FocusProperties.UnsetFocusRect
    }

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        reveal?.reveal()
        passOn {
            if (!isAttached || !childCoordinates.isAttached) return@passOn null
            val field = requireLayoutCoordinates()
            boundsProvider()
                ?.translate(field.localPositionOf(childCoordinates, Offset.Zero))
                ?.let { textFieldRequest(it, field.size.height.toFloat()) }
                ?.translate(0f, reveal?.pending ?: 0f)
        }
    }

    protected open suspend fun passOn(bounds: () -> Rect?) = bringIntoView(bounds)
}
