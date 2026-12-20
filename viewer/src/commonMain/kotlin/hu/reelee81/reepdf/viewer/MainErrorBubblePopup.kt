package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal class MainPanelArea(val column: () -> IntRect?, val free: () -> IntRect?)

internal val LocalMainPanelArea = staticCompositionLocalOf<MainPanelArea?> { null }

internal expect fun overlayPopupProperties(touchable: Boolean): PopupProperties

@Composable
internal fun MainErrorBubblePopup(message: String, field: () -> LayoutCoordinates?, style: MainPanelStyle) {
    val area = LocalMainPanelArea.current ?: return
    val density = LocalDensity.current
    val bounds = MainErrorBubbleBounds.of(area.free(), area.column(), EDGE_DP * density.density) ?: return
    val text = rememberMainErrorBubbleText(message, bounds.width.toFloat(), style)
    val spot = remember { mutableStateOf<MainErrorBubblePlacement.Spot?>(null) }
    val position = remember(text, bounds, density) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val icon = Rect(anchorBounds.left.toFloat(), anchorBounds.top.toFloat(), anchorBounds.right.toFloat(), anchorBounds.bottom.toFloat())
                val box = field()?.takeIf { it.isAttached }?.boxInWindow() ?: icon
                val placed = MainErrorBubblePlacement.place(
                    text, icon, box, bounds.left.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), density.density
                )
                spot.value = placed
                return IntOffset(placed.left.roundToInt(), placed.top.roundToInt())
            }
        }
    }
    Popup(popupPositionProvider = position, properties = overlayPopupProperties(touchable = false)) {
        MainErrorBubble(text, { spot.value }, style, Modifier.testTag(ERROR_BUBBLE_TAG).semantics { this.text = AnnotatedString(message) })
    }
}

internal object MainErrorBubbleBounds {
    fun of(free: IntRect?, column: IntRect?, edge: Float): IntRect? {
        free ?: return null
        val margin = edge.roundToInt()
        val screen = IntRect(free.left + margin, free.top, free.right - margin, free.bottom)
        val inColumn = column?.let { ViewerTooltipPlacement.inColumn(screen, it.left, it.right) } ?: screen
        return inColumn.takeIf { it.width > 0 }
    }
}

private fun LayoutCoordinates.boxInWindow(): Rect = Rect(positionInWindow(), size.toSize())

const val ERROR_BUBBLE_TAG = "error_bubble"

private const val EDGE_DP = 16f
