package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import hu.reelee81.reepdf.viewer.ViewerSelectionHandles.drawHandle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

const val HANDLE_WINDOW_TAG = "handle_window"

internal class HandleWindowPosition(private val side: Float, private val place: () -> ViewerHandlePlace?) : PopupPositionProvider {
    private var last = IntOffset.Zero

    fun corner(): IntOffset {
        val at = ViewerSelectionHandles.windowCorner(place() ?: return last, side)
        last = IntOffset(floor(at.x).toInt(), floor(at.y).toInt())
        return last
    }

    fun extent(): Float = ceil(place()?.let { ViewerSelectionHandles.windowSide(it.along, side) } ?: side)

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        anchorBounds.topLeft + corner()
}

internal class HandleWindowFinger(private var corner: Offset) {
    private var last: Offset? = null

    fun place(change: PointerInputChange): Offset {
        last?.let { corner += it - change.previousPosition }
        last = change.position
        return corner + change.position
    }
}

internal class HandleWindowTouch(
    private val motion: ViewerMotion,
    private val grab: (ViewerSelection.Handle, Offset, (PointerInputChange) -> Offset) -> ViewerDrag?
) {
    var held by mutableStateOf<ViewerSelection.Handle?>(null)
        private set

    suspend fun AwaitPointerEventScope.take(kind: ViewerSelection.Handle, down: PointerInputChange, corner: IntOffset) {
        if (motion.touching) return
        motion.stop()
        val finger = HandleWindowFinger(corner.toOffset())
        val drag = grab(kind, finger.place(down), finger::place) ?: return
        down.consume()
        motion.touching = true
        held = kind
        try {
            drag(down)
        } finally {
            held = null
            motion.touching = false
        }
    }
}

@Composable
internal fun HandleWindows(state: ViewerState, touch: HandleWindowTouch, color: Color) {
    val radius = with(LocalDensity.current) { ViewerSelectionHandles.RADIUS.toPx() }
    for (kind in ViewerSelection.Handle.entries) {
        key(kind) {
            val covered by remember(state, radius) { derivedStateOf { state.isHandleCovered(kind, radius) } }
            if (covered || touch.held == kind) HandleWindow(state, touch, kind, radius, color)
        }
    }
}

@Composable
private fun HandleWindow(state: ViewerState, touch: HandleWindowTouch, kind: ViewerSelection.Handle, radius: Float, color: Color) {
    val density = LocalDensity.current
    val side = with(density) { ceil(ViewerSelectionHandles.WINDOW_SIDE.toPx()) }
    val position = remember(state, side) { HandleWindowPosition(side) { state.handlePlace(kind) } }
    val extent by remember(position) { derivedStateOf { position.extent() } }
    Popup(popupPositionProvider = position, properties = overlayPopupProperties(touchable = true)) {
        Canvas(
            Modifier.size(with(density) { (extent + 1).toDp() })
                .testTag(HANDLE_WINDOW_TAG)
                .pointerInput(touch, position) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        with(touch) { take(kind, down, position.corner()) }
                    }
                }
        ) {
            val place = state.handlePlace(kind) ?: return@Canvas
            val view = state.viewport ?: return@Canvas
            val corner = position.corner().toOffset()
            val top = min(state.uncoveredHeight, view.height)
            clipRect(-corner.x, top - corner.y, view.width - corner.x, view.height - corner.y) {
                drawHandle(place.movedTo(place.corner - corner), radius, color)
            }
        }
    }
}
