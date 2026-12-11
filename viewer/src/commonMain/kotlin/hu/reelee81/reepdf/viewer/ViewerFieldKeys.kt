package hu.reelee81.reepdf.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

internal enum class FieldKey { STAY, CLOSE, PASS }

internal object ViewerFieldKeys {
    fun of(key: Key, closes: Boolean): FieldKey = when (key) {
        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown -> FieldKey.STAY
        Key.Tab, Key.NavigateNext, Key.NavigatePrevious, Key.Escape -> if (closes) FieldKey.CLOSE else FieldKey.STAY
        else -> FieldKey.PASS
    }
}

internal fun Modifier.fieldKeys(onClose: (() -> Unit)?): Modifier = onKeyEvent { event ->
    when (ViewerFieldKeys.of(event.key, onClose != null)) {
        FieldKey.STAY -> true
        FieldKey.CLOSE -> {
            if (event.type == KeyEventType.KeyDown) onClose?.invoke()
            true
        }
        FieldKey.PASS -> false
    }
}
