package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot

@Composable
internal expect fun rememberKeyboardHide(): () -> Unit

@Composable
internal fun KeyboardClosesFirst(isOpen: () -> Boolean) {
    val hide = rememberKeyboardHide()
    val open by rememberUpdatedState(isOpen)
    DisposableEffect(hide) {
        val watch = Snapshot.registerApplyObserver { _, _ ->
            if (!open()) hide()
        }
        onDispose { watch.dispose() }
    }
}
