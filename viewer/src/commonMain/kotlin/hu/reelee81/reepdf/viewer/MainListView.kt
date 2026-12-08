package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect

interface MainListPlatform {
    val now: Long
    fun later(block: () -> Unit)
    fun after(delayMs: Long, block: () -> Unit): () -> Unit
    fun redraw()
}

class MainListView(private val platform: MainListPlatform) : MainListShell {
    internal val grid = LazyGridState()
    internal var bound by mutableIntStateOf(0)
        private set
    var height by mutableIntStateOf(0)
        private set
    var scrollerThumb: IntRect? = null
        internal set
    private val waiters = HashMap<String, MutableList<(ImageBitmap) -> Unit>>()
    private val watchers = ArrayList<() -> Boolean>()
    private var scrollRequested = false
    private var requestedOn: Any? = null

    override val now: Long
        get() = platform.now

    override fun spot(): MainListSpot {
        if (grid.layoutInfo.visibleItemsInfo.isEmpty()) return MainListSpot(null, 0)
        return MainListSpot(grid.firstVisibleItemIndex, -grid.firstVisibleItemScrollOffset)
    }

    override fun visible(): IntRange? {
        val info = grid.layoutInfo
        return MainListGeometry.visible(boxes(info), end(info))
    }

    override fun removedAll(count: Int) = request(0, 0)

    override fun inserted(count: Int) = Unit

    override fun removed(slots: List<Int>) = Unit

    override fun changed(slots: IntRange) {
        bound++
    }

    override fun scrollTo(first: Int, offset: Int) = request(first, -offset)

    override fun later(block: () -> Unit) = platform.later(block)

    override fun after(delayMs: Long, block: () -> Unit): () -> Unit = platform.after(delayMs, block)

    override fun watchLayout(laidOut: () -> Boolean): () -> Unit {
        watchers += laidOut
        platform.later { if (!scrollRequested) poll(laidOut) }
        return { watchers.remove(laidOut) }
    }

    override fun redraw() {
        platform.redraw()
        if (!scrollRequested) pollAll()
    }

    override fun arrived(key: String, image: ImageBitmap) {
        waiters.remove(key)?.forEach { it(image) }
    }

    override fun thumbnailsReset() {
        waiters.clear()
        bound++
    }

    fun reveal(slot: Int) {
        val info = grid.layoutInfo
        val boxes = boxes(info)
        val line = boxes.firstOrNull()?.height ?: return
        val target = MainListGeometry.reveal(slot, boxes, end(info), info.maxSpan, line)
        if (target != null) request(target.index, target.offset) else request(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
    }

    fun isLaidOut(slot: Int): Boolean = grid.layoutInfo.visibleItemsInfo.any { it.index == slot }

    val laidOutCount: Int
        get() = grid.layoutInfo.totalItemsCount

    fun resize(px: Int) {
        height = px
    }

    internal fun waitFor(key: String, arrived: (ImageBitmap) -> Unit): () -> Unit {
        waiters.getOrPut(key) { ArrayList(1) } += arrived
        return {
            waiters[key]?.let { list ->
                list.remove(arrived)
                if (list.isEmpty()) waiters.remove(key)
            }
        }
    }

    internal fun laidOut(layout: Any) {
        if (scrollRequested && layout === requestedOn) return
        scrollRequested = false
        requestedOn = null
        pollAll()
    }

    private fun request(index: Int, offset: Int) {
        scrollRequested = true
        requestedOn = grid.layoutInfo
        grid.requestScrollToItem(index, offset)
    }

    private fun pollAll() {
        if (watchers.isEmpty()) return
        for (watcher in watchers.toList()) poll(watcher)
    }

    private fun poll(watcher: () -> Boolean) {
        if (watcher in watchers && watcher()) watchers.remove(watcher)
    }

    internal companion object {
        fun boxes(info: LazyGridLayoutInfo): List<MainListBox> =
            info.visibleItemsInfo.map { MainListBox(it.index, it.offset.x, it.offset.y, it.size.width, it.size.height) }

        fun end(info: LazyGridLayoutInfo): Int = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
    }
}
