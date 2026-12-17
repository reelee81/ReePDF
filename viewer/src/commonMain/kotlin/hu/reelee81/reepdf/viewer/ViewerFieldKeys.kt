package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.flow.drop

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

internal class ViewerFieldTab : InputTransformation {
    private var tabs by mutableIntStateOf(0)

    override fun TextFieldBuffer.transformInput() {
        if (changes.changeCount != 1) return
        val typed = changes.getRange(0)
        if (typed.length != 1 || asCharSequence()[typed.min] != '\t') return
        revertAllChanges()
        tabs++
    }

    suspend fun follow(onTab: () -> Unit) {
        snapshotFlow { tabs }.drop(1).collect { onTab() }
    }
}

@Composable
internal fun rememberFieldTab(onClose: (() -> Unit)?): InputTransformation {
    val tab = remember { ViewerFieldTab() }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(tab) { tab.follow { close?.invoke() } }
    return tab
}
