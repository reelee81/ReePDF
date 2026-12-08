package hu.reelee81.reepdf

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

class ProbeList(private val screen: MainActivity) {
    private val card: View
        get() = screen.findViewById(R.id.list_card)

    sealed interface Lookup {
        class Found(val node: SemanticsNode) : Lookup
        class Missing(val reply: String) : Lookup
    }

    fun cell(index: String?): Lookup {
        val list = screen.screen.list
        val count = list.count
        val slot = index?.toIntOrNull()?.takeIf { it in 0 until count } ?: return Lookup.Missing("error=range")
        val view = screen.listView
        if (view.laidOutCount != count) return Lookup.Missing("error=layout")
        if (!view.isLaidOut(slot)) {
            view.reveal(slot)
            return Lookup.Missing("error=scrolling")
        }
        val node = nodes(card).firstOrNull { tag(it) == "$CELL$slot" } ?: return Lookup.Missing("error=layout")
        return Lookup.Found(node)
    }

    fun part(cell: SemanticsNode, part: String): SemanticsNode? = descendants(cell).firstOrNull { tag(it) == part }

    fun texts(cell: SemanticsNode): List<String> = descendants(cell).mapNotNull(ProbeSemantics::text)

    fun checked(node: SemanticsNode?): Boolean = node?.config?.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On

    fun named(name: String): SemanticsNode? {
        val description = name.removePrefix(DESCRIPTION).takeIf { name.startsWith(DESCRIPTION) }
        return nodes(screen.window.decorView).firstOrNull { node ->
            if (description != null) {
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("") == description
            } else {
                tag(node) == name
            }
        }
    }

    fun click(node: SemanticsNode?): String {
        if (node == null) return "error=missing"
        if (!card.isShown || disabled(node)) return "error=disabled"
        val action = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return "error=disabled"
        action()
        return "ok=1"
    }

    fun describe(node: SemanticsNode?): String {
        if (node == null) return "error=missing"
        val root = card.rootView
        val window = IntArray(2)
        root.getLocationOnScreen(window)
        val box = ProbeSemantics.box(node)
        val clipped = node.boundsInWindow
        val inside = Rect(floor(clipped.left).toInt(), floor(clipped.top).toInt(), ceil(clipped.right).toInt(), ceil(clipped.bottom).toInt())
        val shown = Rect()
        val seen = card.getGlobalVisibleRect(shown) && inside.width() > 0 && inside.height() > 0 && inside.intersect(shown)
        inside.offset(window[0], window[1])
        return listOf(
            "ok=1",
            "box=$box",
            "visible=${if (seen) ProbeWindow.rect(inside) else "-"}",
            "shown=${ProbeWindow.flag(card.isShown)}",
            "enabled=${ProbeWindow.flag(!disabled(node))}"
        ).joinToString("|")
    }

    fun list(): String = describe(nodes(card).firstOrNull { tag(it) == LIST })

    fun scroller(): String {
        val list = nodes(card).firstOrNull { tag(it) == LIST } ?: return "error=missing"
        val thumb = screen.listView.scrollerThumb?.takeIf { card.isShown } ?: return "ok=1|shown=0"
        val at = list.positionOnScreen
        val left = at.x.roundToInt() + thumb.left
        val top = at.y.roundToInt() + thumb.top
        return "ok=1|shown=1|box=$left,$top,${left + thumb.width},${top + thumb.height}"
    }

    private fun disabled(node: SemanticsNode): Boolean = SemanticsProperties.Disabled in node.config

    private fun tag(node: SemanticsNode): String? = node.config.getOrNull(SemanticsProperties.TestTag)

    private fun descendants(node: SemanticsNode): List<SemanticsNode> = node.children.flatMap { listOf(it) + descendants(it) }

    private fun nodes(view: View): List<SemanticsNode> = when (view) {
        is RootForTest -> view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
        is ViewGroup -> (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) }
        else -> emptyList()
    }

    companion object {
        const val CELL = "cell:"
        const val LIST = "list"
        private const val DESCRIPTION = "desc:"
    }
}
