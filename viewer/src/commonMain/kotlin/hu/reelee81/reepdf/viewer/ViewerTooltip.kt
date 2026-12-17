package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

internal class ViewerTooltipTip(
    val text: String,
    val anchor: IntRect,
    val column: IntRect? = null,
    val bounds: IntRect? = null,
    val owner: Any? = null,
    val announcer: Int? = null
)

internal class ViewerTooltipColumn {
    var coordinates: LayoutCoordinates? = null
}

internal val LocalViewerTooltipColumn = staticCompositionLocalOf<ViewerTooltipColumn?> { null }

@Stable
internal class ViewerTooltipState {
    var current: ViewerTooltipTip? by mutableStateOf(null)
        private set

    var releases by mutableIntStateOf(0)
        private set

    var shown by mutableStateOf(emptyList<ViewerTooltipTip>())
        private set

    internal var host: LayoutCoordinates? = null

    private var nextAnnouncer = 0

    fun show(text: String, anchor: IntRect, column: IntRect? = null) {
        current = ViewerTooltipTip(text, anchor, column)
        releases = 0
    }

    fun announce(text: String, target: LayoutCoordinates, column: LayoutCoordinates?, visible: IntRect?, owner: Any) {
        if (!target.isAttached) return
        val announcer = nextAnnouncer
        nextAnnouncer = (announcer + 1) % ANNOUNCERS
        current = ViewerTooltipTip(text, anchorOf(target, null, null), columnOf(column), boundsOf(visible), owner, announcer)
        releases = 1
    }

    fun announced(announcer: Int): String = current?.takeIf { it.announcer == announcer }?.text.orEmpty()

    fun showing(owner: Any): Boolean = current?.owner == owner || shown.any { it.owner == owner }

    fun release() {
        if (current != null) releases++
    }

    fun dismiss() {
        current = null
    }

    fun appeared(tip: ViewerTooltipTip) {
        if (tip !in shown) shown = shown + tip
    }

    fun faded(tip: ViewerTooltipTip) {
        shown = shown - tip
    }

    fun anchorOf(coordinates: LayoutCoordinates, center: Float?, height: Float?): IntRect {
        val origin = attachedHost()?.localPositionOf(coordinates, Offset.Zero) ?: coordinates.positionInRoot()
        return ViewerTooltipPlacement.anchor(origin, coordinates.size, center, height)
    }

    fun columnOf(panel: LayoutCoordinates?): IntRect? {
        val attached = panel?.takeIf { it.isAttached } ?: return null
        val box = attachedHost()?.localBoundingBoxOf(attached, clipBounds = false) ?: return null
        return IntRect(box.left.roundToInt(), box.top.roundToInt(), box.right.roundToInt(), box.bottom.roundToInt())
    }

    private fun boundsOf(visible: IntRect?): IntRect? {
        visible ?: return null
        val host = attachedHost() ?: return null
        val start = host.windowToLocal(Offset(visible.left.toFloat(), visible.top.toFloat()))
        val end = host.windowToLocal(Offset(visible.right.toFloat(), visible.bottom.toFloat()))
        return IntRect(start.x.roundToInt(), start.y.roundToInt(), end.x.roundToInt(), end.y.roundToInt())
    }

    private fun attachedHost(): LayoutCoordinates? = host?.takeIf { it.isAttached }
}

internal val LocalViewerTooltip = staticCompositionLocalOf<ViewerTooltipState?> { null }

@Composable
internal fun ViewerTooltipHost(colors: ViewerColors, fontFamily: FontFamily, side: Dp = EDGE, content: @Composable () -> Unit) {
    val tooltip = remember { ViewerTooltipState() }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(tooltip, focused) { if (!focused) tooltip.dismiss() }
    LaunchedEffect(tooltip, tooltip.current, tooltip.releases) {
        if (tooltip.current != null && tooltip.releases > 0) {
            delay(HIDE_AFTER_RELEASE_MS.milliseconds)
            tooltip.dismiss()
        }
    }
    Box(
        Modifier.fillMaxSize()
            .onPlaced { tooltip.host = it }
            .onSizeChanged { tooltip.dismiss() }
            .pointerInput(tooltip) { watchTouches(tooltip) }
    ) {
        CompositionLocalProvider(LocalViewerTooltip provides tooltip, content = content)
        TooltipBubbles(tooltip, colors, fontFamily, side)
        TooltipAnnouncers(tooltip)
    }
}

internal fun Modifier.viewerTooltip(
    text: String,
    shown: () -> Boolean = ALWAYS_SHOWN,
    center: Dp? = null,
    height: Dp? = null,
    yieldsToScroll: Boolean = false,
    ignoresScrollStop: Boolean = yieldsToScroll
): Modifier = this then ViewerTooltipElement(text, shown, center, height, yieldsToScroll, ignoresScrollStop)

private suspend fun PointerInputScope.watchTouches(tooltip: ViewerTooltipState) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val changes = event.changes
            if (changes.any { it.changedToDownIgnoreConsumed() } && changes.none { it.previousPressed }) tooltip.dismiss()
            if (changes.any { it.previousPressed } && changes.none { it.pressed }) tooltip.release()
        }
    }
}

@Composable
private fun TooltipBubbles(tooltip: ViewerTooltipState, colors: ViewerColors, fontFamily: FontFamily, side: Dp) {
    val current = tooltip.current
    LaunchedEffect(current) { if (current != null) tooltip.appeared(current) }
    for (tip in tooltip.shown) {
        key(tip) {
            val alpha = remember { Animatable(0f) }
            val leaving = tip !== current
            LaunchedEffect(leaving) {
                if (leaving) {
                    alpha.animateTo(0f, tween(FADE_MS, easing = ACCELERATE_QUAD))
                    tooltip.faded(tip)
                } else {
                    alpha.animateTo(1f, tween(FADE_MS, easing = DECELERATE_QUAD))
                }
            }
            TooltipBubble(tip, if (leaving) "" else TOOLTIP_TAG, { alpha.value }, colors, fontFamily, side)
        }
    }
}

@Composable
private fun TooltipAnnouncers(tooltip: ViewerTooltipState) {
    Row {
        for (announcer in 0 until ANNOUNCERS) {
            val text = tooltip.announced(announcer)
            Box(
                Modifier.size(ANNOUNCER_SIZE).semantics {
                    liveRegion = LiveRegionMode.Polite
                    if (text.isNotEmpty()) contentDescription = text
                }
            )
        }
    }
}

@Composable
private fun TooltipBubble(tip: ViewerTooltipTip, tag: String, alpha: () -> Float, colors: ViewerColors, fontFamily: FontFamily, side: Dp) {
    val density = LocalDensity.current
    val style = TextStyle(
        color = colors.tooltipText,
        fontSize = with(density) { TEXT_SIZE.toSp() },
        lineHeight = with(density) { LINE_HEIGHT.toSp() },
        letterSpacing = LETTER_SPACING,
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        textAlign = TextAlign.Center
    )
    val background = colors.tooltipBackground
    Layout(
        content = {
            Box(
                Modifier.testTag(tag)
                    .viewerShadow(BUBBLE_SHAPE)
                    .background(background, BUBBLE_SHAPE)
                    .padding(horizontal = PADDING_HORIZONTAL, vertical = PADDING_VERTICAL)
            ) {
                BasicText(tip.text, style = style)
            }
        },
        modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha() }
    ) { measurables, constraints ->
        val screen = ViewerTooltipPlacement.area(constraints.maxWidth, constraints.maxHeight, side.roundToPx(), EDGE.roundToPx(), tip.column)
        val area = tip.bounds?.let { ViewerTooltipPlacement.within(screen, it) } ?: screen
        val bubble = measurables.single().measure(Constraints(maxWidth = area.width.coerceAtLeast(0)))
        val at = ViewerTooltipPlacement.place(tip.anchor, IntSize(bubble.width, bubble.height), area, GAP.roundToPx(), keepsInside = tip.bounds != null)
        layout(constraints.maxWidth, constraints.maxHeight) { bubble.place(at) }
    }
}

private class ViewerTooltipElement(
    val text: String,
    val shown: () -> Boolean,
    val center: Dp?,
    val height: Dp?,
    val yieldsToScroll: Boolean,
    val ignoresScrollStop: Boolean
) : ModifierNodeElement<ViewerTooltipNode>() {
    override fun create() = ViewerTooltipNode(text, shown, center, height, yieldsToScroll, ignoresScrollStop)

    override fun update(node: ViewerTooltipNode) {
        node.text = text
        node.shown = shown
        node.center = center
        node.height = height
        node.yieldsToScroll = yieldsToScroll
        node.ignoresScrollStop = ignoresScrollStop
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "viewerTooltip"
        properties["text"] = text
        properties["center"] = center
        properties["height"] = height
        properties["yieldsToScroll"] = yieldsToScroll
        properties["ignoresScrollStop"] = ignoresScrollStop
    }

    override fun equals(other: Any?): Boolean =
        other is ViewerTooltipElement && other.text == text && other.shown === shown && other.center == center && other.height == height &&
            other.yieldsToScroll == yieldsToScroll && other.ignoresScrollStop == ignoresScrollStop

    override fun hashCode(): Int =
        ((((text.hashCode() * 31 + shown.hashCode()) * 31 + center.hashCode()) * 31 + height.hashCode()) * 31 + yieldsToScroll.hashCode()) * 31 +
            ignoresScrollStop.hashCode()
}

private class ViewerTooltipNode(
    var text: String,
    var shown: () -> Boolean,
    var center: Dp?,
    var height: Dp?,
    var yieldsToScroll: Boolean,
    var ignoresScrollStop: Boolean
) : DelegatingNode(), CompositionLocalConsumerModifierNode {
    init {
        delegate(SuspendingPointerInputModifierNode { watchLongPress() })
    }

    private suspend fun PointerInputScope.watchLongPress() {
        awaitEachGesture {
            val pointer = awaitTooltipPress(ignoresScrollStop)
            if (pointer == null || !shown()) return@awaitEachGesture
            val tooltip = currentValueOf(LocalViewerTooltip) ?: return@awaitEachGesture
            tooltip.show(text, anchor(tooltip), tooltip.columnOf(currentValueOf(LocalViewerTooltipColumn)?.coordinates))
            currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.LongPress)
            if (yieldsToScroll) {
                awaitReleaseOrScroll(pointer)
                return@awaitEachGesture
            }
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }

    private fun anchor(tooltip: ViewerTooltipState): IntRect {
        val density = requireDensity()
        return tooltip.anchorOf(
            requireLayoutCoordinates(),
            center?.let { with(density) { it.toPx() } },
            height?.let { with(density) { it.toPx() } }
        )
    }
}

internal suspend fun AwaitPointerEventScope.awaitTooltipPress(ignoresScrollStop: Boolean): PointerId? {
    val down = awaitFirstDown(requireUnconsumed = ignoresScrollStop, pass = PointerEventPass.Initial)
    val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        }
    }
    return down.id.takeIf { released == null }
}

internal suspend fun AwaitPointerEventScope.awaitReleaseOrScroll(pointer: PointerId) {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == pointer } ?: return
        if (!change.pressed) {
            change.consume()
            return
        }
        if (awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == pointer }?.isConsumed != false) return
    }
}

const val TOOLTIP_TAG = "tooltip"

private val ALWAYS_SHOWN = { true }
private const val ANNOUNCERS = 2
private val ANNOUNCER_SIZE = 1.dp
private val ACCELERATE_QUAD = Easing { it * it }
private val DECELERATE_QUAD = Easing { 1f - (1f - it) * (1f - it) }
private const val HIDE_AFTER_RELEASE_MS = 1500L
private const val FADE_MS = 500
private val EDGE = 16.dp
internal val SCREEN_SIDE = 6.dp
private val GAP = 8.dp
private val BUBBLE_SHAPE = RoundedCornerShape(8.dp)
private val PADDING_HORIZONTAL = 12.dp
private val PADDING_VERTICAL = 8.dp
private val TEXT_SIZE = 13.dp
private val LINE_HEIGHT = 20.dp
private val LETTER_SPACING = 0.01785714.em
