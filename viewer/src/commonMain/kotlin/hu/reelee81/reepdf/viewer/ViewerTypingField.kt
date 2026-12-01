package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
    val cursor = draft.cursor
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { TextFieldState(text, TextRange(cursor)) }
    val typed = remember(editor) {
        InputTransformation {
            val next = asCharSequence().toString()
            val end = selection.end
            val now = editor.typed(next, end, sameText = next == originalText.toString())
            if (now == null) {
                revertAllChanges()
            } else if (now.shownText != next || now.cursor != end) {
                replace(0, length, now.shownText)
                selection = TextRange(now.cursor)
            }
        }
    }

    LaunchedEffect(text, cursor) {
        if (field.text.toString() != text || field.selection.end != cursor) field.show(text, cursor)
    }
    LaunchedEffect(field, editor) {
        snapshotFlow { field.text.toString() to field.selection.end }.collect { (next, end) ->
            val open = editor.typing ?: return@collect
            if (next == open.shownText && end == open.cursor) return@collect
            val now = editor.typed(next, end, sameText = next == open.shownText) ?: return@collect
            if (now.shownText != next || now.cursor != end) field.show(now.shownText, now.cursor)
        }
    }
    LaunchedEffect(focusRequests) {
        focus.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(Unit) {
        onDispose { keyboard?.hide() }
    }

    Box(Modifier.offset(-OFFSCREEN, -OFFSCREEN).size(0.dp)) {
        BasicTextField(
            state = field,
            modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).focusRequester(focus),
            inputTransformation = typed,
            textStyle = TextStyle(color = Color.Transparent, fontFamily = fontFamily, fontWeight = FontWeight(mark.weight)),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(Color.Transparent)
        )
    }
}

private fun ViewerEditor.typed(next: String, end: Int, sameText: Boolean): ViewerTypingDraft? {
    if (sameText) moveCaret(end) else typeText(next, end)
    return typing
}

private val ViewerTypingDraft.shownText: String
    get() = mark.text?.text.orEmpty()

private fun TextFieldState.show(text: String, cursor: Int) {
    edit {
        replace(0, length, text)
        selection = TextRange(cursor)
    }
}

private val OFFSCREEN = 4000.dp
