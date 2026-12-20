package hu.reelee81.reepdf

import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.viewer.ERROR_BUBBLE_TAG
import hu.reelee81.reepdf.viewer.MainPanelTags
import hu.reelee81.reepdf.viewer.mainSwitchParts
import kotlin.math.roundToInt

class ProbePanels(private val screen: MainActivity) {
    private val fields = screen.screen.fields
    private val places = screen.panelPlaces

    fun node(tag: String): ProbeList.Hit? {
        val main = ProbeMain(screen)
        return main.panels().firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }?.let { ProbeList.Hit(it, main.host) }
    }

    fun text(field: MainField): String = fields.text(field)

    fun error(field: MainField): String = node(MainPanelTags.field(field))?.node?.config?.getOrNull(SemanticsProperties.Error).orEmpty()

    fun checked(tag: String): Boolean = node(tag)?.node?.config?.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On

    fun enabled(tag: String): Boolean = node(tag)?.node?.config?.let { SemanticsProperties.Disabled !in it } == true

    fun usable(field: MainField): Boolean = node(MainPanelTags.field(field))?.host?.isShown == true && enabled(MainPanelTags.field(field))

    fun focused(): MainField? = places.focused

    fun cursor(): Int = places.focused?.let { fields.selection(it).start } ?: -1

    fun focus(field: MainField): Boolean {
        val hit = node(MainPanelTags.field(field)) ?: return false
        if (!hit.host.isShown || SemanticsProperties.Disabled in hit.node.config) return false
        if (places.focused != field) act(hit, SemanticsActions.RequestFocus)
        return places.focused == field
    }

    fun setText(field: MainField, value: String) {
        val hit = node(MainPanelTags.field(field)) ?: return
        hit.node.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(value))
    }

    fun select(field: MainField, start: Int, end: Int) {
        val hit = node(MainPanelTags.field(field)) ?: return
        hit.node.config.getOrNull(SemanticsActions.SetSelection)?.action?.invoke(start, end, true)
    }

    fun insert(field: MainField, value: String) {
        val hit = node(MainPanelTags.field(field)) ?: return
        hit.node.config.getOrNull(SemanticsActions.InsertTextAtCursor)?.action?.invoke(AnnotatedString(value))
    }

    fun deleteBack() {
        val view = screen.window.decorView.findFocus() ?: return
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    fun done(field: MainField) {
        node(MainPanelTags.field(field))?.let { act(it, SemanticsActions.OnImeAction) }
    }

    fun info(field: MainField, at: Int?): String {
        val hit = node(MainPanelTags.field(field)) ?: return "error=missing"
        val text = fields.text(field)
        val selection = fields.selection(field)
        val layout = layout(hit)
        return listOf(
            "ok=1",
            "text=${ProbeWindow.clean(text)}",
            "enc=${Uri.encode(text)}",
            "hint=${ProbeWindow.clean(hint(field, hit))}",
            "selStart=${selection.min}",
            "selEnd=${selection.max}",
            "focused=${ProbeWindow.flag(places.focused == field)}",
            "error=${ProbeWindow.clean(error(field))}",
            "lines=${layout?.lineCount ?: 0}",
            "textSpan=${textSpan(field, text, layout)}",
            "caret=${caret(field, layout, at)}",
            "classifier=${ProbeSemantics.classifier(hit.node)}",
            ProbeList(screen).describe(hit).removePrefix("ok=1|")
        ).joinToString("|")
    }

    fun errorBubble(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "error=api"
        val decor = screen.window.decorView
        val bubble = WindowInspector.getGlobalWindowViews()
            .filter { it !== decor }
            .flatMap(ProbeList::hits)
            .firstOrNull { tag(it) == ERROR_BUBBLE_TAG && it.host.isShown } ?: return "ok=1|shown=0"
        val root = bubble.host.rootView
        val window = IntArray(2).also(root::getLocationOnScreen)
        val text = bubble.node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        return listOf(
            "ok=1",
            "shown=1",
            "focused=${places.focused?.let(::probeName) ?: "-"}",
            "text=${ProbeWindow.clean(text)}",
            "box=${ProbeSemantics.box(bubble.node)}",
            "window=${window[0]},${window[1]},${window[0] + root.width},${window[1] + root.height}"
        ).joinToString("|")
    }

    fun thumbBox(tag: String, position: Int): String {
        val hit = node(tag) ?: return "error=switch"
        val at = hit.node.positionOnScreen
        val parts = mainSwitchParts(screen.resources.displayMetrics.density, 1, position)
        val left = at.x
        val top = at.y
        fun box(r: Rect) = "${(left + r.left).roundToInt()},${(top + r.top).roundToInt()},${(left + r.right).roundToInt()},${(top + r.bottom).roundToInt()}"
        return listOf(
            "ok=1",
            "thumb=${box(parts.thumb)}",
            "track=${box(parts.track)}",
            "checked=${ProbeWindow.flag(checked(tag))}"
        ).joinToString("|")
    }

    fun click(tag: String): String = ProbeList(screen).click(node(tag))

    private fun hint(field: MainField, hit: ProbeList.Hit): String =
        if (field == MainField.NAME) fields.hint else hit.node.config.getOrNull(SemanticsProperties.HintText).orEmpty()

    private fun textSpan(field: MainField, text: String, layout: TextLayoutResult?): String {
        if (text.isEmpty() || layout == null) return "-"
        val box = places.textOnScreen(field) ?: return "-"
        return "${(box.left + layout.getLineLeft(0)).roundToInt()},${(box.left + layout.getLineRight(0)).roundToInt()}"
    }

    private fun caret(field: MainField, layout: TextLayoutResult?, at: Int?): String {
        val box = places.textOnScreen(field)
        if (layout == null || box == null || at == null || at !in 0..layout.layoutInput.text.length) return "-"
        val line = layout.getCursorRect(at)
        return "${(box.left + line.left).roundToInt()},${(box.top + line.top).roundToInt()},${(box.top + line.bottom).roundToInt()}"
    }

    private fun layout(hit: ProbeList.Hit): TextLayoutResult? {
        val results = mutableListOf<TextLayoutResult>()
        hit.node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.firstOrNull()
    }

    private fun act(hit: ProbeList.Hit, key: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>) {
        hit.node.config.getOrNull(key)?.action?.invoke()
    }

    private fun tag(hit: ProbeList.Hit): String? = hit.node.config.getOrNull(SemanticsProperties.TestTag)

    companion object {
        val FIELDS = mapOf(
            "rows" to MainField.ROWS,
            "columns" to MainField.COLUMNS,
            "margin" to MainField.MARGIN,
            "x" to MainField.X,
            "y" to MainField.Y,
            "name" to MainField.NAME
        )

        fun probeName(field: MainField): String = FIELDS.entries.first { it.value == field }.key
    }
}
