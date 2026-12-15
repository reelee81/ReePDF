package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

internal class ViewerFieldFinger : InputTransformation {
    private var rests = false
    private var selected = false

    fun start() {
        rests = true
        selected = false
    }

    fun end() {
        rests = false
    }

    override fun TextFieldBuffer.transformInput() {
        if (!rests || changes.changeCount > 0) return
        if (selected) selection = originalSelection else selected = !selection.collapsed
    }
}

internal fun Modifier.fieldFinger(finger: ViewerFieldFinger): Modifier = pointerInput(finger) {
    awaitEachGesture { followRestingFinger(finger) }
}

internal suspend fun AwaitPointerEventScope.followRestingFinger(finger: ViewerFieldFinger) {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    if (down.type == PointerType.Mouse) return
    finger.start()
    try {
        do {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
        } while (change != null && change.pressed && (change.position - down.position).getDistance() <= viewConfiguration.touchSlop)
    } finally {
        finger.end()
    }
}
