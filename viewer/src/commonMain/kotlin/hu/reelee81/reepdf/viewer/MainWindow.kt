package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout

@Composable
fun MainWindow(screen: MainScreenState, main: @Composable () -> Unit, above: @Composable (MainOwnScreen) -> Unit) {
    val own = screen.own
    Box(Modifier.fillMaxSize()) {
        if (screen.isRestored) AwakeWhile({ !own.isOpen }, main)
        own.shown?.let { shown -> key(shown) { above(shown) } }
        Box(Modifier.fillMaxSize().touchesPassUnless { own.pausesTouch })
    }
}

@Composable
private fun AwakeWhile(awake: () -> Boolean, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val shown = if (awake()) measurables.map { it.measure(constraints) } else emptyList()
        layout(constraints.maxWidth, constraints.maxHeight) { shown.forEach { it.place(0, 0) } }
    }
}
