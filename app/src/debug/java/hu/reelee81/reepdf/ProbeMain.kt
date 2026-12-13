package hu.reelee81.reepdf

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import hu.reelee81.reepdf.viewer.MainScreenTags
import hu.reelee81.reepdf.viewer.TOOLTIP_TAG

class ProbeMain(private val screen: MainActivity) {
    val host: View
        get() = host(screen.window.decorView) ?: screen.window.decorView

    fun panels(): List<SemanticsNode> = nodes(root(), setOf(MainScreenTags.LIST_CARD, MainScreenTags.LAYER))

    fun layer(): List<SemanticsNode> =
        nodes(root(), setOf(MainScreenTags.TOP_PANEL)).firstOrNull { tag(it) == MainScreenTags.LAYER }?.let { nodes(it, emptySet()) }.orEmpty()

    fun tooltip(): String {
        val bubble = panels().lastOrNull { tag(it) == TOOLTIP_TAG } ?: return "ok=1|shown=0"
        val text = bubble.children.firstNotNullOfOrNull(ProbeSemantics::text)
        return "ok=1|shown=1|text=${ProbeWindow.clean(text)}|box=${ProbeSemantics.box(bubble)}"
    }

    private fun root(): SemanticsNode? = (host as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode

    private fun nodes(node: SemanticsNode?, skipped: Set<String>): List<SemanticsNode> =
        if (node == null || tag(node) in skipped) emptyList() else listOf(node) + node.children.flatMap { nodes(it, skipped) }

    private fun tag(node: SemanticsNode): String? = node.config.getOrNull(SemanticsProperties.TestTag)

    private fun host(view: View): View? = when (view) {
        is RootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { host(view.getChildAt(it)) }
        else -> null
    }
}
