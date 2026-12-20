package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class ViewerHeldText(
    val page: Int,
    val center: ViewerTextPoint,
    val along: ViewerTextPoint,
    val away: Float,
    val lineHeight: Float,
    val lift: Float
) {
    fun isOnItsLine(point: Offset): Boolean =
        abs((point.x - center.x) * along.y - (point.y - center.y) * along.x) <= SAME_LINE

    private companion object {
        const val SAME_LINE = 0.01f
    }
}

internal data class ViewerLens(val size: Size, val zoom: Float, val corner: Float, val elevation: Float, val shift: Offset) {
    fun source(center: Offset, viewWidth: Float): Rect {
        val shown = size / zoom
        val x = if (viewWidth > shown.width) center.x.coerceIn(shown.width / 2, viewWidth - shown.width / 2) else center.x
        return Rect(Offset(x - shown.width / 2, center.y - shown.height / 2), shown)
    }

    fun place(center: Offset, screen: Rect, lift: Float = 0f): IntOffset = IntOffset(
        (center.x + shift.x - size.width / 2).coerceIn(screen.left, max(screen.left, screen.right - size.width)).roundToInt(),
        (center.y + shift.y - lift - size.height / 2).coerceIn(screen.top, max(screen.top, screen.bottom - size.height)).roundToInt()
    )

    companion object {
        private val WIDTH = 100.dp
        private val HEIGHT = 48.dp
        private val LIFT = 42.dp
        private val ELEVATION = 4.dp
        private const val ZOOM = 1.25f

        fun standard(density: Density, corner: Float): ViewerLens = with(density) {
            ViewerLens(Size(WIDTH.toPx(), HEIGHT.toPx()), ZOOM, corner, ELEVATION.toPx(), Offset(0f, -LIFT.toPx()))
        }
    }
}

internal class ViewerMagnifier(private val state: ViewerState, look: () -> ViewerLens, private val reach: Float, private val tallestLine: Float) {
    private val place = Animatable(Offset.Zero, Offset.VectorConverter)
    private var page by mutableStateOf<Int?>(null)
    private var heldLift by mutableFloatStateOf(0f)

    val lens by lazy(LazyThreadSafetyMode.NONE, look)

    fun center(): Offset {
        val shown = page ?: return Offset.Unspecified
        return onScreen(shown, place.value) ?: Offset.Unspecified
    }

    fun lift(): Float = heldLift * (state.viewport?.zoom ?: 0f)

    suspend fun follow() = coroutineScope {
        snapshotFlow(::target).collect { held ->
            if (held == null) {
                page = null
                return@collect
            }
            heldLift = held.lift
            val at = Offset(held.center.x, held.center.y)
            if (page == held.page && !held.isOnItsLine(place.value)) {
                this@coroutineScope.launch { place.animateTo(at) }
            } else {
                place.snapTo(at)
                page = held.page
            }
        }
    }

    private fun target(): ViewerHeldText? {
        val held = state.heldText() ?: return null
        val view = state.viewport ?: return null
        if (held.away * view.zoom > reach || held.lineHeight * view.zoom > tallestLine) return null
        val at = onScreen(held.page, Offset(held.center.x, held.center.y)) ?: return null
        val bottom = min(view.height, state.uncoveredHeight)
        return held.takeIf { at.x >= 0f && at.x <= view.width && at.y >= 0f && at.y <= bottom }
    }

    private fun onScreen(page: Int, point: Offset): Offset? = state.screenRect(page, Rect(point, Size.Zero))?.topLeft

    companion object {
        val REACH = 50.dp
        val TALLEST_LINE = 38.dp
    }
}

@Composable
internal fun rememberViewerMagnifier(state: ViewerState): ViewerMagnifier? {
    val look = rememberTextLens() ?: return null
    val density = LocalDensity.current
    val magnifier = remember(state, density, look) {
        with(density) { ViewerMagnifier(state, look, ViewerMagnifier.REACH.toPx(), ViewerMagnifier.TALLEST_LINE.toPx()) }
    }
    LaunchedEffect(magnifier) { magnifier.follow() }
    return magnifier
}

@Composable
internal fun ViewerGlass(magnifier: ViewerMagnifier, screen: () -> Rect, background: Color, draw: DrawScope.(area: Rect) -> Unit) {
    val isShown by remember(magnifier) { derivedStateOf { magnifier.center().isSpecified } }
    if (!isShown) return
    val lens = magnifier.lens
    val density = LocalDensity.current
    Canvas(
        Modifier
            .offset { magnifier.center().takeIf { it.isSpecified }?.let { lens.place(it, screen(), magnifier.lift()) } ?: IntOffset.Zero }
            .size(with(density) { lens.size.toDpSize() })
            .shadow(with(density) { lens.elevation.toDp() }, RoundedCornerShape(lens.corner), clip = true)
            .semantics { this[MagnifiedPlace] = { magnifier.center() - Offset(0f, screen().top) } }
    ) {
        val center = magnifier.center()
        if (center.isUnspecified) return@Canvas
        val area = lens.source(center, screen().width)
        drawRect(background)
        withTransform({
            scale(lens.zoom, lens.zoom, Offset.Zero)
            translate(-area.left, -area.top)
        }) { draw(area) }
    }
}

@Composable
internal expect fun rememberTextLens(): (() -> ViewerLens)?

private val MagnifiedPlace = SemanticsPropertyKey<() -> Offset>("MagnifierPositionInRoot")
