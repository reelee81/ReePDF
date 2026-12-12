package hu.reelee81.reepdf.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo

internal class ViewerFieldFocus {
    internal var target: FocusTargetModifierNode? = null

    val isInside: Boolean
        get() = target?.focusState?.hasFocus == true
}

internal fun Modifier.fieldFocus(focus: ViewerFieldFocus): Modifier = this then FieldFocusElement(focus)

private data class FieldFocusElement(private val focus: ViewerFieldFocus) : ModifierNodeElement<FieldFocusNode>() {
    override fun create() = FieldFocusNode(focus)

    override fun update(node: FieldFocusNode) = node.follow(focus)

    override fun InspectorInfo.inspectableProperties() {
        name = "fieldFocus"
    }
}

private class FieldFocusNode(private var focus: ViewerFieldFocus) : DelegatingNode() {
    private val target = delegate(FocusTargetModifierNode(Focusability.Never))

    override fun onAttach() {
        focus.target = target
    }

    override fun onDetach() = leave()

    fun follow(next: ViewerFieldFocus) {
        leave()
        focus = next
        next.target = target
    }

    private fun leave() {
        if (focus.target === target) focus.target = null
    }
}
