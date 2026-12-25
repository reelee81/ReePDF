package hu.reelee81.reepdf

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import hu.reelee81.reepdf.core.LineDirection
import hu.reelee81.reepdf.viewer.MainOwnViewer
import hu.reelee81.reepdf.viewer.ViewerMarkKind
import hu.reelee81.reepdf.viewer.ViewerState
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.geometry.Rect as ComposeRect

class ProbeTyped(private val screen: MainActivity, private val own: MainOwnViewer) {
    private val state: ViewerState = own.state
    private val surface: Rect? = ProbeSurface.box(screen, state.viewport, state.bottomGap)

    fun state(): String {
        val editor = state.editor
        val open = editor.typing
        val text = open?.mark?.text?.text
        val handles = open?.takeIf { editor.showsTypedHandles }
        return (listOf(
            "open=${flag(open != null)}",
            "page=${open?.mark?.page ?: "-"}",
            "new=${open?.let { flag(it.isNew) } ?: "-"}",
            "len=${text?.length ?: "-"}",
            "enc=${text?.let(Uri::encode) ?: "-"}",
            "anchor=${open?.anchor ?: "-"}",
            "cursor=${open?.cursor ?: "-"}",
            "touch=${open?.let { flag(it.touch) } ?: "-"}",
            "box=${ProbeSurface.onScreen(surface, state.typedBox())}",
            "caret=${open?.let { line(it.cursor) } ?: "-"}",
            "handles=${flag(handles != null)}",
            "start=${handles?.let { point(min(it.anchor, it.cursor)) } ?: "-"}",
            "end=${handles?.let { point(max(it.anchor, it.cursor)) } ?: "-"}",
            "drop=${flag(editor.showsCaretHandle)}",
            "turn=${ProbeViewer.turn(open?.mark?.text?.matrix?.let { LineDirection.of(it[0], it[1]) })}",
            "knobs=${ProbeViewer(screen, own).drawnHandles()}",
            "fieldFocus=${field()?.let { flag(it.config.getOrNull(SemanticsProperties.Focused) == true) } ?: "-"}",
            "keyboard=${state.keyboardCover}",
            "visibleBottom=${visibleBottom() ?: "-"}",
            "density=${"%.4f".format(Locale.ROOT, screen.resources.displayMetrics.density)}",
            "zoom=${state.viewport?.zoom?.let { "%.4f".format(Locale.ROOT, it) } ?: "-"}",
            "undo=${editor.undoSteps}",
            "dragging=${flag(editor.draggedText != null)}",
            "panel=${editor.panel?.name ?: "none"}",
            "tool=${editor.settings.tool.name}",
            "editing=${flag(editor.isActive)}",
            "marks=${typedMarks().size}",
            "surface=${ProbeSurface.text(state.viewport, surface)}"
        ) + ProbeTextMenu.keys() + ProbeWindow.keys(screen)).joinToString("|")
    }

    fun fieldInfo(): String {
        val node = field() ?: return "error=field"
        val text = node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        val selection = node.config.getOrNull(SemanticsProperties.TextSelectionRange)
        return listOf(
            "ok=1",
            "enc=${Uri.encode(text)}",
            "selStart=${selection?.min ?: "-"}",
            "selEnd=${selection?.max ?: "-"}",
            "focused=${flag(node.config.getOrNull(SemanticsProperties.Focused) == true)}",
            "box=${ProbeSemantics.box(node)}",
            "keyboard=${state.keyboardCover}",
            "visibleBottom=${visibleBottom() ?: "-"}"
        ).joinToString("|")
    }

    fun caret(index: String?): String {
        val at = index?.toIntOrNull() ?: return "error=index"
        val length = state.editor.typing?.mark?.text?.text?.length ?: return "error=open"
        if (at !in 0..length) return "error=index"
        val (top, bottom) = state.typedCaretLine(at) ?: return "error=ready"
        if (surface == null) return "error=surface"
        return "ok=1|top=${shown(top)}|bottom=${shown(bottom)}"
    }

    fun marks(): String {
        val found = typedMarks().map { (page, box, line) ->
            "${ProbeSurface.onScreen(surface, state.screenRect(page, box))}@${ProbeSurface.onScreen(surface, state.screenRect(page, line))}"
        }
        return "ok=1|count=${found.size}|marks=${found.joinToString(";").ifEmpty { "-" }}"
    }

    fun type(text: String): String {
        val node = field() ?: return "error=field"
        val done = node.config.getOrNull(SemanticsActions.InsertTextAtCursor)?.action?.invoke(AnnotatedString(text)) == true
        return "ok=1|done=${flag(done)}|${after()}"
    }

    fun key(name: String?, modifiers: String?, times: String?): String {
        val code = name?.let { KeyEvent.keyCodeFromString("KEYCODE_$it") } ?: return "error=key"
        if (code == KeyEvent.KEYCODE_UNKNOWN) return "error=key"
        var meta = 0
        for (modifier in modifiers?.split(',').orEmpty().filter { it.isNotEmpty() && it != "-" }) {
            meta = meta or (MODIFIERS[modifier] ?: return "error=modifier")
        }
        val count = times?.toIntOrNull() ?: 1
        if (count !in 1..MAX_KEYS) return "error=count"
        val decor = screen.window.decorView
        val handled = (1..count).map {
            val down = SystemClock.uptimeMillis()
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).joinToString(",") { action ->
                val event = KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KEY_FLAGS, InputDevice.SOURCE_KEYBOARD)
                flag(decor.dispatchKeyEvent(event))
            }
        }
        return "ok=1|handled=${handled.joinToString(";")}|${after()}"
    }

    fun clipboard(): String {
        val clipboard = screen.getSystemService(ClipboardManager::class.java) ?: return "error=clipboard"
        val has = clipboard.primaryClipDescription?.hasMimeType("text/*") == true
        val clip = clipboard.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        return "ok=1|has=${flag(has)}|enc=${text?.let(Uri::encode) ?: "-"}"
    }

    fun setClipboard(text: String): String {
        val clipboard = screen.getSystemService(ClipboardManager::class.java) ?: return "error=clipboard"
        ClipData.newPlainText(CLIP_LABEL, text).let(clipboard::setPrimaryClip)
        return clipboard()
    }

    fun clearClipboard(): String {
        val clipboard = screen.getSystemService(ClipboardManager::class.java) ?: return "error=clipboard"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "error=api"
        clipboard.clearPrimaryClip()
        return clipboard()
    }

    fun keyboard(action: String?): String {
        val view = screen.currentFocus ?: return "error=focus"
        val keyboard = screen.getSystemService(InputMethodManager::class.java) ?: return "error=keyboard"
        val done = when (action) {
            "show" -> keyboard.showSoftInput(view, 0)
            "hide" -> keyboard.hideSoftInputFromWindow(view.windowToken, 0)
            else -> return "error=action"
        }
        return "ok=1|done=${flag(done)}|keyboard=${state.keyboardCover}"
    }

    private fun after(): String {
        val open = state.editor.typing ?: return "open=0"
        return "open=1|enc=${Uri.encode(open.mark.text?.text.orEmpty())}|anchor=${open.anchor}|cursor=${open.cursor}|touch=${flag(open.touch)}"
    }

    private fun line(index: Int): String {
        val (top, bottom) = state.typedCaretLine(index) ?: return "-"
        if (surface == null) return "-"
        return "${shown(top)},${shown(bottom)}"
    }

    private fun point(index: Int): String = state.typedCaretLine(index)?.second?.takeIf { surface != null }?.let(::shown) ?: "-"

    private fun shown(at: Offset): String {
        val box = surface ?: return "-"
        return "%.1f,%.1f".format(Locale.ROOT, box.left + at.x, box.top + at.y)
    }

    private fun visibleBottom(): Int? {
        val root = ProbeSurface.root(screen) ?: return null
        val at = IntArray(2)
        root.getLocationOnScreen(at)
        return at[1] + root.height - state.keyboardCover
    }

    private fun field(): SemanticsNode? = ProbeSemantics.nodes(screen).lastOrNull { SemanticsActions.InsertTextAtCursor in it.config }

    private fun typedMarks(): List<Triple<Int, ComposeRect, ComposeRect>> {
        val editor = state.editor
        return editor.state.added.keys.sorted().flatMap { page ->
            editor.addedMarks(page).filter { it.kind == ViewerMarkKind.TYPED }.mapNotNull { mark ->
                val points = mark.path.points
                if (points.size < LINE_POINTS) return@mapNotNull null
                Triple(page, bounds(points, points.size), bounds(points, LINE_POINTS))
            }
        }
    }

    private fun bounds(points: FloatArray, count: Int): ComposeRect {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (at in 0 until count step 2) {
            left = min(left, points[at])
            top = min(top, points[at + 1])
            right = max(right, points[at])
            bottom = max(bottom, points[at + 1])
        }
        return ComposeRect(left, top, right, bottom)
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private companion object {
        const val MAX_KEYS = 50
        const val LINE_POINTS = 8
        const val CLIP_LABEL = "ReePDF probe"
        const val KEY_FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        val MODIFIERS = mapOf(
            "shift" to (KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON),
            "ctrl" to (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON),
            "alt" to (KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
        )
    }
}
