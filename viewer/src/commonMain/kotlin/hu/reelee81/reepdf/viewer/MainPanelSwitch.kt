package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.SwitchStep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

class MainSwitchParts(val thumb: Rect, val track: Rect)

fun mainSwitchParts(scale: Float, last: Int, position: Int): MainSwitchParts {
    val geometry = MainSwitchGeometry(scale, last)
    return MainSwitchParts(geometry.thumb(position.toFloat()), geometry.track())
}

@Composable
fun MainPanelSwitch(
    icon: ImageVector,
    label: String,
    position: () -> Int,
    last: Int,
    style: MainPanelStyle,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    stateTexts: List<String> = emptyList()
) {
    val density = LocalDensity.current
    val geometry = remember(density, last) { MainSwitchGeometry(density.density, last) }
    val painter = rememberVectorPainter(icon)
    val shown = position()
    val live by rememberUpdatedState(position)
    val step by rememberUpdatedState(onStep)
    val motion = remember { MainSwitchMotion(shown) }
    LaunchedEffect(shown) { motion.follow(shown) }
    LaunchedEffect(shown, motion.settles, motion.dragging) {
        if (motion.dragging || motion.offset == shown.toFloat()) return@LaunchedEffect
        animate(motion.offset, shown.toFloat(), animationSpec = tween(ANIMATION_MS, easing = AccelerateDecelerate)) { value, _ ->
            motion.animationFrame(value)
        }
    }
    val toggle = { step(motion.next(live(), last)) }
    Box(
        modifier.size(geometry.widthDp.dp, geometry.heightDp.dp)
            .viewerTooltip(label, yieldsToScroll = true)
            .semantics {
                contentDescription = label
                if (last == 1) {
                    role = Role.Switch
                    toggleableState = ToggleableState(shown > 0)
                } else {
                    role = Role.Button
                    stateTexts.getOrNull(shown)?.let { stateDescription = it }
                }
                onClick {
                    toggle()
                    true
                }
            }
            .pointerInput(geometry) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown()
                        val tracker = VelocityTracker()
                        tracker.addPointerInputChange(down)
                        val slop = viewConfiguration.touchSlop
                        val onThumb = geometry.hitsThumb(down.position, motion.offset, slop)
                        val startOffset = motion.offset
                        var touchX = down.position.x
                        var left = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            tracker.addPointerInputChange(change)
                            if (change.isConsumed && !motion.dragging) break
                            if (!change.pressed) {
                                if (motion.dragging) {
                                    val target = motion.release(geometry, tracker.calculateVelocity().x, MINIMUM_FLING.toPx(), change.isConsumed)
                                    change.consume()
                                    if (target != null && target != live()) step(target)
                                } else if (geometry.clicks(change.position, down.position, slop, left)) {
                                    change.consume()
                                    toggle()
                                }
                                return@awaitEachGesture
                            }
                            if (!motion.dragging && geometry.leaves(change.position, slop)) left = true
                            val dx = change.position.x - down.position.x
                            if (!motion.dragging && onThumb && geometry.startsDrag(dx, change.position.y - down.position.y, slop)) {
                                motion.startDrag()
                                touchX = change.position.x
                                change.consume()
                                if (last == 1) continue
                            }
                            if (motion.dragging) {
                                change.consume()
                                if (last == 1) {
                                    val next = geometry.stepped(motion.offset, change.position.x - touchX)
                                    if (next != motion.offset) {
                                        touchX = change.position.x
                                        motion.dragTo(next)
                                    }
                                } else {
                                    motion.dragTo(geometry.detented(startOffset, dx))
                                }
                            } else {
                                val lastPass = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                                if (!motion.keepsGesture(takenElsewhere = lastPass?.isConsumed != false)) break
                            }
                        }
                    } finally {
                        motion.abandon()
                    }
                }
            }
            .drawBehind { drawSwitch(geometry, motion.offset, shown, painter, style) }
    )
}

internal class MainSwitchMotion(position: Int) {
    private var committed = position
    private var rising = true
    var offset by mutableFloatStateOf(position.toFloat())
        private set
    var dragging by mutableStateOf(false)
        private set
    var settles by mutableIntStateOf(0)
        private set

    fun animationFrame(value: Float) {
        if (!dragging) offset = value
    }

    fun dragTo(value: Float) {
        if (dragging) offset = value
    }

    fun follow(position: Int) {
        rising = SwitchStep.risingAfter(committed, position, rising)
        committed = position
    }

    fun next(position: Int, last: Int): Int {
        follow(position)
        return SwitchStep.next(position, last, rising).position
    }

    fun startDrag() {
        dragging = true
    }

    fun keepsGesture(takenElsewhere: Boolean): Boolean = dragging || !takenElsewhere

    fun release(geometry: MainSwitchGeometry, velocity: Float, minimumFling: Float, cancelled: Boolean): Int? {
        if (!dragging) return null
        settle()
        return if (cancelled) null else geometry.released(offset, velocity, minimumFling)
    }

    fun abandon() {
        if (dragging) settle()
    }

    private fun settle() {
        dragging = false
        settles++
    }
}

internal class MainSwitchGeometry(private val scale: Float, val last: Int) {
    val range = TRAVEL * scale
    val widthDp = ICON + GAP + SWITCH_WIDTH + (last - 1) * TRAVEL
    val width = widthDp * scale
    val heightDp = HEIGHT
    val height = HEIGHT * scale
    val icon = ICON * scale
    val centerY = height / 2
    val pillLeft = (ICON + GAP + 2 * INSET + PILL_SIDE) * scale
    val pillRight = (ICON + GAP + SWITCH_WIDTH - 2 * INSET - PILL_SIDE + (last - 1) * TRAVEL) * scale
    val pillHeight = PILL_HEIGHT * scale
    val pillTop = centerY - pillHeight / 2
    val thumbRadius = THUMB_RADIUS * scale
    val shadowRadius = SHADOW_RADIUS * scale
    val markRadius = MARK * scale

    fun thumbCenterX(offset: Float): Float = (ICON + GAP + THUMB_BOX / 2 + offset * TRAVEL) * scale

    fun markX(): Float = thumbCenterX(1f)

    fun thumb(offset: Float): Rect = Rect(Offset(thumbCenterX(offset), centerY), THUMB_BOX / 2 * scale)

    fun track(): Rect = Rect(
        (ICON + GAP) * scale,
        centerY - THUMB_BOX / 2 * scale,
        (ICON + GAP + SWITCH_WIDTH + (last - 1) * TRAVEL) * scale,
        centerY + THUMB_BOX / 2 * scale
    )

    fun shadowShift(on: Boolean): Float = (if (on) ON_SHADOW_SHIFT else OFF_SHADOW_SHIFT) * scale

    fun hitsThumb(point: Offset, offset: Float, slop: Float): Boolean {
        val half = THUMB_BOX / 2 * scale + slop
        return abs(point.x - thumbCenterX(offset)) <= half && abs(point.y - centerY) <= half
    }

    fun startsDrag(dx: Float, dy: Float, slop: Float): Boolean =
        if (last == 1) abs(dx) > slop || abs(dy) > slop else abs(dx) > slop

    fun stepped(offset: Float, dx: Float): Float = (offset + dx / range).coerceIn(0f, 1f)

    fun detented(start: Float, dx: Float): Float = SwitchStep.detent(start + dx / range, last, DETENT_BAND)

    fun released(offset: Float, velocity: Float, minimumFling: Float): Int =
        when {
            last != 1 -> SwitchStep.nearest(offset, last)
            abs(velocity) > minimumFling -> if (velocity > 0) 1 else 0
            else -> if (offset > HALF) 1 else 0
        }

    fun leaves(point: Offset, slop: Float): Boolean =
        point.x < -slop || point.x >= width + slop || point.y < -slop || point.y >= height + slop

    fun clicks(up: Offset, down: Offset, slop: Float, left: Boolean): Boolean =
        if (last == 1) !left && !leaves(up, slop) else abs(up.x - down.x) <= slop

    private companion object {
        const val ICON = 24f
        const val GAP = 6f
        const val HEIGHT = 48f
        const val THUMB_BOX = 27f
        const val INSET = 11f / 3
        const val TRAVEL = THUMB_BOX - 2 * INSET
        const val SWITCH_WIDTH = 2 * TRAVEL + 2 * INSET
        const val THUMB_RADIUS = 10f
        const val PILL_SIDE = 4f
        const val PILL_HEIGHT = 14f
        const val MARK = 2f
        const val SHADOW_RADIUS = 14f
        const val OFF_SHADOW_SHIFT = 4f / 3
        const val ON_SHADOW_SHIFT = 4.9f / 3
        const val DETENT_BAND = 0.25f
        const val HALF = 0.5f
    }
}

private fun DrawScope.drawSwitch(geometry: MainSwitchGeometry, offset: Float, position: Int, icon: VectorPainter, style: MainPanelStyle) {
    val colors = style.viewerColors
    val on = position > 0
    translate(0f, geometry.centerY - geometry.icon / 2) {
        with(icon) { draw(Size(geometry.icon, geometry.icon), colorFilter = ColorFilter.tint(style.viewerColors.panelLabel)) }
    }
    val checkedTrack = colors.switchTrack.of(ReeColorState.CHECKED)
    val uncheckedTrack = colors.switchTrack.default
    if (geometry.last == 1) {
        drawTrackPart(geometry, geometry.pillLeft, geometry.pillRight, if (on) checkedTrack else uncheckedTrack)
    } else {
        val thumbCenter = geometry.thumbCenterX(offset)
        drawTrackPart(geometry, if (on) thumbCenter else geometry.pillLeft, geometry.pillRight, uncheckedTrack)
        if (on) drawTrackPart(geometry, geometry.pillLeft, thumbCenter, checkedTrack)
        val mark = style.viewerColors.switchMark
        drawCircle(
            if (on && thumbCenter >= geometry.markX()) mark.of(ReeColorState.CHECKED) else mark.default,
            geometry.markRadius,
            Offset(geometry.markX(), geometry.centerY)
        )
    }
    val center = Offset(geometry.thumbCenterX(offset), geometry.centerY)
    val shadowCenter = center + Offset(0f, geometry.shadowShift(on))
    drawCircle(
        Brush.radialGradient(
            colorStops = (if (on) ON_SHADOW else OFF_SHADOW).map { (radius, alpha) ->
                radius / SHADOW_EDGE to Color.Black.copy(alpha = alpha / FULL_ALPHA)
            }.toTypedArray(),
            center = shadowCenter,
            radius = geometry.shadowRadius
        ),
        geometry.shadowRadius,
        shadowCenter
    )
    drawCircle(if (on) colors.switchThumb.of(ReeColorState.CHECKED) else colors.switchThumb.default, geometry.thumbRadius, center)
}

private fun DrawScope.drawTrackPart(geometry: MainSwitchGeometry, left: Float, right: Float, color: Color) {
    if (right <= left) return
    clipRect(left, geometry.pillTop, right, geometry.pillTop + geometry.pillHeight) {
        val radius = geometry.pillHeight / 2
        drawRoundRect(
            color,
            Offset(geometry.pillLeft, geometry.pillTop),
            Size(geometry.pillRight - geometry.pillLeft, geometry.pillHeight),
            CornerRadius(radius, radius)
        )
    }
}

private val AccelerateDecelerate = Easing { fraction -> (cos((fraction + 1) * PI) / 2 + 0.5).toFloat() }

private val MINIMUM_FLING = 50.dp
private const val ANIMATION_MS = 250
private const val FULL_ALPHA = 255f
private const val SHADOW_EDGE = 42f
private val OFF_SHADOW = listOf(
    0f to 45f, 28f to 45f, 29f to 36f, 30f to 23f, 31f to 12f, 32f to 5f, 33f to 2f, 38f to 1f, 39f to 0f, 42f to 0f
)
private val ON_SHADOW = listOf(
    0f to 52f, 26f to 52f, 27f to 55f, 28f to 51f, 29f to 43f, 30f to 35f, 31f to 23f, 32f to 15f, 33f to 8.5f, 34f to 4f,
    38f to 4f, 39f to 2.5f, 41f to 1f, 42f to 0f
)
