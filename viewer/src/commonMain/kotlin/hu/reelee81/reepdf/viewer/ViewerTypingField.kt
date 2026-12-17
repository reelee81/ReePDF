package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

@Composable
internal fun ViewerTypingField(editor: ViewerEditor, focusRequests: Int, fontFamily: FontFamily) {
    val draft = editor.typing ?: return
    val mark = draft.mark.text ?: return
    val text = mark.text
    val anchor = draft.anchor
    val cursor = draft.cursor
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { ViewerFieldFocus() }
    val link = remember(editor) { ViewerTypedLink(editor, TextFieldState(text, TextRange(anchor, cursor))) { fieldFocus.isInside } }

    LaunchedEffect(link, text, anchor, cursor) {
        link.show()
    }
    LaunchedEffect(link) {
        snapshotFlow { link.value }.collect { link.follow() }
    }
    LaunchedEffect(focusRequests) {
        editor.awaitSelectionRelease()
        focus.requestFocus()
        keyboard?.show()
    }
    KeyboardClosesFirst { editor.isActive && editor.typing != null }
    val tab = rememberFieldTab(editor::commitTyping)

    Box(Modifier.offset(-OFFSCREEN, -OFFSCREEN).size(0.dp)) {
        BasicTextField(
            state = link.state,
            modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).fieldFocus(fieldFocus).focusRequester(focus).onPreviewKeyEvent { event -> stepsByLine(link, event) || leavesTouch(editor, event) }.fieldKeys(editor::commitTyping),
            inputTransformation = tab.then(link.input),
            textStyle = TextStyle(color = Color.Transparent, fontFamily = fontFamily, fontWeight = FontWeight(mark.weight)),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(Color.Transparent)
        )
    }
}

internal data class ViewerTypedValue(val text: String, val selection: TextRange)

internal class ViewerTypedLink(private val editor: ViewerEditor, val state: TextFieldState, private val hasFocus: () -> Boolean) {
    val value: ViewerTypedValue
        get() = ViewerTypedValue(state.text.toString(), state.selection)

    private var settled = value

    val input = InputTransformation {
        val next = ViewerTypedValue(asCharSequence().toString(), selection)
        val now = change(next, sameText = next.text == originalText.toString())
        if (now == null) {
            revertAllChanges()
        } else {
            put(now)
            settled = now
        }
    }

    fun show() {
        val now = editor.typing?.shown ?: return
        if (value != now) state.edit { put(now) }
        settled = now
    }

    fun follow() {
        val now = editor.typing?.shown ?: return
        val next = value
        if (next == settled) return
        settled = next
        if (next != now) change(next, sameText = next.text == now.text)
        show()
    }

    fun step(by: ViewerLineStep, extends: Boolean) {
        follow()
        editor.moveCaretByLine(by, extends)
        show()
    }

    private fun change(next: ViewerTypedValue, sameText: Boolean): ViewerTypedValue? {
        val chosen = next.selection
        when {
            !sameText -> editor.typeText(next.text, chosen.end, chosen.start)
            hasFocus() -> editor.moveCaret(chosen.end, chosen.start)
        }
        return editor.typing?.shown
    }

    private fun TextFieldBuffer.put(now: ViewerTypedValue) {
        if (toString() != now.text) replace(0, length, now.text)
        if (selection != now.selection) selection = now.selection
    }
}

private val ViewerTypingDraft.shown: ViewerTypedValue
    get() = ViewerTypedValue(mark.text?.text.orEmpty(), TextRange(anchor, cursor))

private fun stepsByLine(link: ViewerTypedLink, event: KeyEvent): Boolean {
    val step = ViewerFieldKeys.lineStep(event.key, ctrl = event.isCtrlPressed, alt = event.isAltPressed, meta = event.isMetaPressed) ?: return false
    if (event.type == KeyEventType.KeyDown) link.step(step, extends = event.isShiftPressed)
    return true
}

private fun leavesTouch(editor: ViewerEditor, event: KeyEvent): Boolean {
    val copies = ViewerFieldKeys.copies(event.key, ctrl = event.isCtrlPressed, shift = event.isShiftPressed, alt = event.isAltPressed, meta = event.isMetaPressed)
    if (event.type == KeyEventType.KeyDown && copies) editor.leaveTouch()
    return false
}

private val OFFSCREEN = 4000.dp
