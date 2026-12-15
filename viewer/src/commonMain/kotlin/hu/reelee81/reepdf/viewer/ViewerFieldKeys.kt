package hu.reelee81.reepdf.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

internal object ViewerFieldKeys {
    fun leaves(key: Key): Boolean = when (key) {
        Key.Tab, Key.NavigateNext, Key.NavigatePrevious, Key.Escape -> true
        else -> false
    }

    fun stays(key: Key): Boolean = when (key) {
        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown -> true
        else -> false
    }

    fun submits(key: Key): Boolean = key == Key.Enter || key == Key.NumPadEnter

    fun lineStep(key: Key, ctrl: Boolean, alt: Boolean, meta: Boolean): ViewerLineStep? = if (ctrl || alt || meta) null else when (key) {
        Key.DirectionUp, Key.NumPadDirectionUp -> ViewerLineStep.UP
        Key.DirectionDown, Key.NumPadDirectionDown -> ViewerLineStep.DOWN
        Key.PageUp, Key.NumPadPageUp -> ViewerLineStep.FIRST
        Key.PageDown, Key.NumPadPageDown -> ViewerLineStep.LAST
        else -> null
    }

    fun copies(key: Key, ctrl: Boolean, shift: Boolean, alt: Boolean, meta: Boolean): Boolean = !shift && !alt && !meta && when (key) {
        Key.C, Key.Insert, Key.NumPadInsert -> ctrl
        Key.Copy -> !ctrl
        else -> false
    }
}

internal fun Modifier.fieldKeys(onClose: (() -> Unit)?, enterCloses: Boolean = false): Modifier = onPreviewKeyEvent { event ->
    val leaves = ViewerFieldKeys.leaves(event.key) || (enterCloses && ViewerFieldKeys.submits(event.key))
    if (leaves && event.type == KeyEventType.KeyDown) onClose?.invoke()
    leaves
}.onKeyEvent { event -> ViewerFieldKeys.stays(event.key) }
