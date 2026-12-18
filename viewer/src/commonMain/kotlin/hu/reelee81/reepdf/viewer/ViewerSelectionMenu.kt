package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import kotlin.math.max
import kotlin.math.min

@Composable
internal fun ViewerPageMenu(state: ViewerState, area: () -> Rect, onCopy: () -> Unit) {
    val page = state.selectionPage
    SelectionMenu(
        actions = TextMenuAction.ofPage(state.selection.isWholePage(page)),
        onAction = { action ->
            when (action) {
                TextMenuAction.COPY -> onCopy()
                TextMenuAction.SELECT_ALL -> state.selection.selectAll(page)
                TextMenuAction.CUT, TextMenuAction.PASTE -> Unit
            }
        },
        owner = state.selection,
        bounds = { state.selectionBounds() },
        hasHandles = { true },
        area = area
    )
}

@Composable
internal fun ViewerTypedMenu(state: ViewerState, actions: ViewerActions, area: () -> Rect) {
    val editor = state.editor
    val open = editor.typing ?: return
    val length = open.mark.text?.text?.length ?: return
    SelectionMenu(
        actions = TextMenuAction.ofTyped(open.anchor, open.cursor, length, rememberClipboardHasText(actions)),
        onAction = { action ->
            when (action) {
                TextMenuAction.CUT -> editor.cutTyped()?.let(actions::onCopy)
                TextMenuAction.COPY -> editor.copyTyped()?.let(actions::onCopy)
                TextMenuAction.PASTE -> actions.clipboardText()?.let(editor::pasteTyped)
                TextMenuAction.SELECT_ALL -> editor.selectAllTyped()
            }
        },
        owner = editor,
        bounds = { typedBounds(state) },
        hasHandles = { editor.showsTypedHandles },
        area = area
    )
}

@Composable
private fun SelectionMenu(
    actions: List<TextMenuAction>,
    onAction: (TextMenuAction) -> Unit,
    owner: Any,
    bounds: () -> Rect?,
    hasHandles: () -> Boolean,
    area: () -> Rect
) {
    val density = LocalDensity.current
    val handles = with(density) { (ViewerSelectionHandles.RADIUS * 2).toPx() }
    val room = with(density) { TextMenuPlacement.ROOM.toPx() }
    TextMenu(actions, onAction, owner) {
        val shown = area()
        bounds()?.let { TextMenuPlacement.content(it.translate(Offset(shown.left, shown.top)), shown, if (hasHandles()) handles else 0f, room) }
    }
}

@Composable
private fun rememberClipboardHasText(actions: ViewerActions): Boolean {
    val focused = LocalWindowInfo.current.isWindowFocused
    val has = remember { mutableStateOf(actions.clipboardHasText()) }
    LaunchedEffect(focused) {
        if (focused) has.value = actions.clipboardHasText()
    }
    return has.value
}

private fun typedBounds(state: ViewerState): Rect? {
    val editor = state.editor
    val open = editor.typing ?: return null
    val text = open.mark.text ?: return null
    val font = editor.textFonts?.font(text.weight) ?: return null
    val zoom = state.viewport?.zoom ?: return null
    val origin = state.screenRect(open.mark.page, Rect.Zero) ?: return null
    val quads = ViewerTypedLayout.selectionQuads(font, text, open.anchor, open.cursor)
    val box = if (quads.isEmpty()) {
        ViewerTypedFrame.caretBox(text, font, open.cursor)
    } else {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (at in quads.indices step 2) {
            left = min(left, quads[at])
            top = min(top, quads[at + 1])
            right = max(right, quads[at])
            bottom = max(bottom, quads[at + 1])
        }
        Rect(left, top, right, bottom)
    }
    return Rect(origin.left + box.left * zoom, origin.top + box.top * zoom, origin.left + box.right * zoom, origin.top + box.bottom * zoom)
}
