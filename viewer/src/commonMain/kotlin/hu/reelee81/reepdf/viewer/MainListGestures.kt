package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.unit.IntRect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Stable
internal class MainListScroller(private val list: MainScreenList, private val view: MainListView, private val metrics: MainListMetrics) {
    var dragging by mutableStateOf(false)
        private set
    private var center by mutableIntStateOf(0)

    fun paint(scope: DrawScope, icon: Painter, color: Color) {
        view.scrollerThumb = null
        if (list.count == 0 || list.dragging) return
        val info = view.grid.layoutInfo
        val size = info.viewportSize
        if (size.width <= 0 || size.height <= 0) return
        val track = metrics.track(size.height)
        val thumb = MainListGeometry.thumb(track, metrics.scrollerAspect, size.width, if (dragging) center else center(info, track))
        view.scrollerThumb = IntRect(thumb.left, thumb.top, thumb.left + thumb.width, thumb.top + thumb.height)
        scope.translate(thumb.left.toFloat(), thumb.top.toFloat()) {
            with(icon) { draw(Size(thumb.width.toFloat(), thumb.height.toFloat()), colorFilter = ColorFilter.tint(color)) }
        }
    }

    fun grab(position: Offset): Boolean {
        if (list.count == 0 || list.dragging) return false
        val info = view.grid.layoutInfo
        val size = info.viewportSize
        val track = metrics.track(size.height)
        val center = center(info, track)
        if (!MainListGeometry.onThumb(track, metrics.scrollerAspect, size.width, center, position.x, position.y)) return false
        this.center = center
        dragging = true
        return true
    }

    fun dragTo(y: Float) {
        val info = view.grid.layoutInfo
        val line = info.visibleItemsInfo.firstOrNull()?.size?.height ?: return
        if (line <= 0) return
        val size = info.viewportSize
        val columns = info.maxSpan
        val maxScroll = MainListGeometry.maxScroll(list.count, columns, line, size.height, info.beforeContentPadding, info.afterContentPadding)
        val (center, target) = MainListGeometry.dragTarget(
            metrics.track(size.height), metrics.scrollerAspect, y, maxScroll, columns, line, list.count
        )
        this.center = center
        view.grid.requestScrollToItem(target.index, target.offset)
    }

    fun release() {
        dragging = false
    }

    suspend fun stopFling() = view.grid.stopScroll()

    private fun center(info: LazyGridLayoutInfo, track: MainListTrack): Int {
        val line = info.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
        if (line <= 0) return MainListGeometry.thumbCenter(track, metrics.scrollerAspect, 0, 0)
        val columns = info.maxSpan
        val scrolled = MainListGeometry.scrolled(view.grid.firstVisibleItemIndex, view.grid.firstVisibleItemScrollOffset, columns, line)
        val maxScroll = MainListGeometry.maxScroll(
            list.count, columns, line, info.viewportSize.height, info.beforeContentPadding, info.afterContentPadding
        )
        return MainListGeometry.thumbCenter(track, metrics.scrollerAspect, scrolled, maxScroll)
    }
}

@Stable
internal class MainListReorder(private val screen: MainScreenState, private val view: MainListView, private val metrics: MainListMetrics) {
    var key by mutableStateOf<Any?>(null)
        private set
    var onButton = false
    private var active by mutableStateOf(false)
    private var startX = 0f
    private var startY = 0f
    private var dx by mutableFloatStateOf(0f)
    private var dy by mutableFloatStateOf(0f)
    private var anchor by mutableStateOf(Offset.Zero)
    private var awaited = -1
    private var scrollSince = NOT_SCROLLING
    private var released: Offset? = null
    private var settled by mutableFloatStateOf(0f)

    fun itemAt(position: Offset): LazyGridItemInfo? {
        val info = view.grid.layoutInfo
        return info.visibleItemsInfo.lastOrNull { item ->
            val left = item.offset.x + metrics.side
            val top = item.offset.y + info.beforeContentPadding
            position.x >= left && position.x <= left + item.size.width && position.y >= top && position.y <= top + item.size.height
        }
    }

    fun mayLift(): Boolean = screen.operations.mayLift()

    fun lift(item: LazyGridItemInfo, scope: CoroutineScope) {
        key = item.key
        startX = (item.offset.x + metrics.side).toFloat()
        startY = (item.offset.y + view.grid.layoutInfo.beforeContentPadding).toFloat()
        dx = 0f
        dy = 0f
        anchor = Offset(startX, startY)
        awaited = -1
        scrollSince = NOT_SCROLLING
        released = null
        settled = 0f
        active = true
        screen.operations.dragStarted()
        scope.launch {
            while (active) {
                if (!needsFrames()) {
                    scrollSince = NOT_SCROLLING
                    snapshotFlow { !active || needsFrames() }.first { it }
                    continue
                }
                withFrameMillis { now ->
                    if (reached() && scroll(now)) {
                        current()?.let { anchor = it }
                        move()
                    }
                }
            }
        }
    }

    fun dragBy(delta: Offset) {
        dx = delta.x
        dy = delta.y
        move()
    }

    fun drop(scope: CoroutineScope) {
        if (!active) return
        active = false
        released = Offset(startX + dx, startY + dy) - anchor
        scope.launch {
            animate(0f, 1f, animationSpec = tween(DROP_MS, easing = ACCELERATE_DECELERATE)) { value, _ -> settled = value }
            key = null
            released = null
            val list = screen.list
            val changed = list.dragEnded()
            if (changed) {
                snapshotFlow { view.grid.isScrollInProgress }.first { !it }
                screen.operations.awaitStart(MainStarter.DRAG)
            }
            screen.operations.dropped(changed)
        }
    }

    fun shift(): Offset {
        released?.let { return it * (1f - settled) }
        return Offset(startX + dx, startY + dy) - anchor
    }

    private fun current(): Offset? {
        val info = view.grid.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return null
        return Offset((item.offset.x + metrics.side).toFloat(), (item.offset.y + info.beforeContentPadding).toFloat())
    }

    private fun box(item: LazyGridItemInfo, before: Int): MainListBox =
        MainListBox(item.index, item.offset.x + metrics.side, item.offset.y + before, item.size.width, item.size.height)

    private fun reached(): Boolean {
        if (awaited < 0) return true
        val item = view.grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        if (item.index != awaited) return false
        awaited = -1
        current()?.let { anchor = it }
        return true
    }

    private fun move() {
        if (!active || !reached()) return
        val info = view.grid.layoutInfo
        val items = info.visibleItemsInfo
        val selectedItem = items.firstOrNull { it.key == key } ?: return
        val before = info.beforeContentPadding
        val viewport = info.viewportSize.height
        val after = info.afterContentPadding
        val selected = box(selectedItem, before)
        val x = (startX + dx).toInt()
        val y = MainListGeometry.dragTop((startY + dy).toInt(), selected.height, before, viewport, after)
        if (!MainListGeometry.moved(selected, x, y)) return
        val boxes = items.map { box(it, before) }
        val top = MainListGeometry.dragTop((startY + dy).roundToInt(), selected.height, before, viewport, after)
        val targets = MainListGeometry.swapTargets(selected, boxes, (startX + dx).roundToInt(), top)
        if (targets.isEmpty()) return
        val target = MainListGeometry.dropTarget(selected, targets, x, y) ?: return
        val first = view.grid.firstVisibleItemIndex
        val offset = view.grid.firstVisibleItemScrollOffset
        screen.list.dragMoved(selected.index, target.index)
        view.grid.requestScrollToItem(first, offset)
        anchor = Offset(target.left.toFloat(), target.top.toFloat())
        awaited = target.index
    }

    private fun needsFrames(): Boolean {
        if (awaited >= 0) return true
        val info = view.grid.layoutInfo
        val selected = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        return overflow(info, selected) != 0
    }

    private fun overflow(info: LazyGridLayoutInfo, selected: LazyGridItemInfo): Int = MainListGeometry.edgeOverflow(
        (startY + dy).toInt(), dy, selected.size.height, info.beforeContentPadding, info.viewportSize.height, info.afterContentPadding
    )

    private fun scroll(now: Long): Boolean {
        if (!active || awaited >= 0) return false
        val info = view.grid.layoutInfo
        val selected = info.visibleItemsInfo.firstOrNull { it.key == key }
        if (selected == null) {
            scrollSince = NOT_SCROLLING
            return false
        }
        val overflow = overflow(info, selected)
        if (overflow == 0) {
            scrollSince = NOT_SCROLLING
            return false
        }
        val elapsed = if (scrollSince == NOT_SCROLLING) 0L else now - scrollSince
        val step = MainListGeometry.edgeScroll(metrics.maxDragStep, selected.size.height, overflow, elapsed)
        if (scrollSince == NOT_SCROLLING) scrollSince = now
        view.grid.dispatchRawDelta(step.toFloat())
        return true
    }

    private companion object {
        const val NOT_SCROLLING = Long.MIN_VALUE
    }
}

internal suspend fun PointerInputScope.watchList(
    reorder: MainListReorder,
    scroller: MainListScroller,
    scope: CoroutineScope,
    haptics: HapticFeedback,
    pressed: () -> Unit
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    pressed()
    reorder.onButton = false
    if (scroller.grab(down.position)) {
        down.consume()
        scope.launch { scroller.stopFling() }
        try {
            followThumb(down.id, scroller)
        } finally {
            scroller.release()
        }
        return@awaitEachGesture
    }
    val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitRelease(down) }
    if (released != null || reorder.onButton) return@awaitEachGesture
    val item = reorder.itemAt(down.position)?.takeIf { reorder.mayLift() }
    if (item == null) {
        awaitReleaseOrScroll(down.id)
        return@awaitEachGesture
    }
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    reorder.lift(item, scope)
    try {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach(PointerInputChange::consume)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change != null && change.pressed) reorder.dragBy(change.position - down.position)
        } while (change != null && change.pressed)
    } finally {
        reorder.drop(scope)
    }
}

private suspend fun AwaitPointerEventScope.awaitRelease(down: PointerInputChange) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.any { it.id != down.id && it.changedToDownIgnoreConsumed() }) return
        val change = event.changes.firstOrNull { it.id == down.id } ?: return
        if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return
    }
}

private suspend fun AwaitPointerEventScope.followThumb(pointer: PointerId, scroller: MainListScroller) {
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach(PointerInputChange::consume)
        val change = event.changes.firstOrNull { it.id == pointer }
        if (change == null || !change.pressed) break
        if (change.positionChangedIgnoreConsumed()) scroller.dragTo(change.position.y)
    }
}

private val ACCELERATE_DECELERATE = Easing { (cos((it + 1f) * PI) / 2.0 + 0.5).toFloat() }
private const val DROP_MS = 200
