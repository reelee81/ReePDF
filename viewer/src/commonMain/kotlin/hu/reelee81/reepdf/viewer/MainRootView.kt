package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.core.MainAutoScroll
import hu.reelee81.reepdf.core.MainFieldReveal
import kotlin.math.roundToInt

@Stable
class MainRootView {
    internal val scroll = ScrollState(0)
    internal var viewport: LayoutCoordinates? = null
    internal var content: LayoutCoordinates? = null
    private var size = IntSize.Zero
    private var auto: MainAutoScroll? = null

    internal var layerReady by mutableStateOf(false)
        private set

    val scrolled: Int
        get() = scroll.value

    internal val pending: Float
        get() {
            val outer = viewport?.takeIf { it.isAttached } ?: return 0f
            val inner = content?.takeIf { it.isAttached } ?: return 0f
            return -scroll.value - outer.localPositionOf(inner, Offset.Zero).y
        }

    private val beforeAuto: Int
        get() = auto?.before(scroll.value, scroll.maxValue) ?: scroll.value

    fun scrollTo(y: Int) {
        auto = null
        scroll.dispatchRawDelta((y - scroll.value).toFloat())
    }

    fun prepareLayer() {
        layerReady = true
    }

    internal fun resized(size: IntSize): Boolean {
        if (size == this.size) return false
        this.size = size
        return true
    }

    internal fun reveal(field: LayoutCoordinates?): Boolean = moveTo(positionFor(field, scroll.value))

    internal fun settle(field: LayoutCoordinates?): Boolean = moveTo(positionFor(field, beforeAuto))

    private fun positionFor(field: LayoutCoordinates?, start: Int): Int {
        val inner = content?.takeIf { it.isAttached } ?: return start
        if (field?.isAttached != true) return start
        val top = inner.localPositionOf(field, Offset.Zero).y.roundToInt()
        return MainFieldReveal.position(start, top, top + field.size.height, scroll.viewportSize)
    }

    private fun moveTo(y: Int): Boolean {
        val from = beforeAuto
        if (y == scroll.value || scroll.dispatchRawDelta((y - scroll.value).toFloat()) == 0f) return false
        auto = MainAutoScroll(from, scroll.value)
        return true
    }
}
