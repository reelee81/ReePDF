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

    fun copies(key: Key, ctrl: Boolean, shift: Boolean, alt: Boolean, meta: Boolean): Boolean = !shift && !alt && !meta && when (key) {
        Key.C, Key.Insert, Key.NumPadInsert -> ctrl
        Key.Copy -> !ctrl
        else -> false
    }
}

internal fun Modifier.fieldKeys(onClose: (() -> Unit)?): Modifier = onPreviewKeyEvent { event ->
    val leaves = ViewerFieldKeys.leaves(event.key)
    if (leaves && event.type == KeyEventType.KeyDown) onClose?.invoke()
    leaves
}.onKeyEvent { event -> ViewerFieldKeys.stays(event.key) }
