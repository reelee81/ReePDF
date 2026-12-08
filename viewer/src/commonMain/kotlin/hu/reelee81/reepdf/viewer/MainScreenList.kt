package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import hu.reelee81.reepdf.core.CropperStart
import hu.reelee81.reepdf.core.MainListButtons
import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageSelection
import hu.reelee81.reepdf.core.PdfCropRect
import kotlinx.coroutines.CompletableDeferred

class MainListCells(
    val groups: Int,
    private val widths: FloatArray?,
    private val heights: FloatArray?,
    private val fallbackWidth: Float,
    private val fallbackHeight: Float
) {
    fun width(group: Int): Float = widths?.getOrNull(group) ?: fallbackWidth

    fun height(group: Int): Float = heights?.getOrNull(group) ?: fallbackHeight

    companion object {
        val EMPTY = MainListCells(0, null, null, 0f, 0f)
    }
}

data class MainListCell(val group: Int, val label: String, val width: Float, val height: Float, val mark: Int, val cropped: Boolean)

interface MainListShell {
    val now: Long
    fun spot(): MainListSpot
    fun visible(): IntRange?
    fun removedAll(count: Int)
    fun inserted(count: Int)
    fun removed(slots: List<Int>)
    fun changed(slots: IntRange)
    fun scrollTo(first: Int, offset: Int)
    fun later(block: () -> Unit)
    fun after(delayMs: Long, block: () -> Unit): () -> Unit
    fun watchLayout(laidOut: () -> Boolean): () -> Unit
    fun redraw()
    fun arrived(key: String, image: ImageBitmap)
    fun thumbnailsReset()
}

class MainScreenList internal constructor(
    private val shell: MainScreenShell,
    private val held: () -> Boolean,
    private val shown: () -> NupConfig
) {
    private var slots by mutableStateOf<IntArray?>(null)
    private var dragFrom by mutableIntStateOf(NO_DRAG)
    private var dragTo by mutableIntStateOf(NO_DRAG)
    private var pendingOrder: List<Int>? = null
    private var slotsBeforeDrag: IntArray? = null
    private var allMark: AllMark? = null
    private var arraysVersion = 0
    private var arrivals: CompletableDeferred<Unit>? = null
    private var heading: MainListSpot? = null

    var cells by mutableStateOf(MainListCells.EMPTY)
        private set
    var selection by mutableStateOf(PageSelection.none(0))
        private set
    var arrays by mutableStateOf(EMPTY_ARRAYS, referentialEqualityPolicy())
        private set
    var defaultPosition by mutableIntStateOf(NupGeometry.DEFAULT_POSITION)
    var cropAllPages by mutableStateOf(false)
    var built by mutableStateOf<NupConfig?>(null)
    var reloading by mutableStateOf(false)
        private set
    var dragging by mutableStateOf(false)
        private set

    val count: Int
        get() = slots?.size ?: cells.groups

    val mapping: NupConfig
        get() = built ?: shown()

    val per: Int
        get() = MainPages.perGroup(mapping)

    val rotation: IntArray
        get() = arrays.rotation

    val positions: IntArray
        get() = arrays.position

    val crops: Map<Int, PdfCropRect>
        get() = arrays.crops

    val selectedCount: Int
        get() {
            val chosen = selection
            val slots = slots ?: return chosen.count
            return slots.count { it in chosen }
        }

    val buttons: MainListButtons
        get() = MainListButtons.of(count, selectedCount)

    val mainMark: Int
        get() {
            val selected = selectedGroups()
            if (selected.isNotEmpty()) return markOf(selected)
            val arrays = arrays
            val slots = slots
            val count = count
            val per = per
            val defaultPosition = defaultPosition
            allMark?.let { cached ->
                if (cached.arrays === arrays && cached.slots === slots && cached.count == count && cached.per == per &&
                    cached.defaultPosition == defaultPosition
                ) return cached.mark
            }
            val mark = markOf(groups(MainPages.positionTargets(emptyList(), count)))
            allMark = AllMark(arrays, slots, count, per, defaultPosition, mark)
            return mark
        }

    fun group(slot: Int): Int = order().group(slot)

    fun shownOrder(): (Int) -> Int = order()::group

    fun groups(slots: List<Int>): List<Int> {
        val order = order()
        return slots.map(order::group)
    }

    fun cell(slot: Int): MainListCell {
        val group = order().group(slot)
        val cells = cells
        val per = per
        val arrays = arrays
        val defaultPosition = defaultPosition
        return MainListCell(
            group = group,
            label = MainPages.label(group, cells.groups),
            width = cells.width(group),
            height = cells.height(group),
            mark = MainPages.positionMark(MainPages.positionsOf(listOf(group), per, arrays.position, defaultPosition), defaultPosition),
            cropped = MainPages.isCropped(group, per, arrays.crops)
        )
    }

    fun isSelected(slot: Int): Boolean = group(slot) in selection

    fun currentPosition(slots: List<Int>): Int? =
        MainPages.positionsOf(groups(slots), per, arrays.position, defaultPosition).singleOrNull()

    fun cropperStart(slot: Int): CropperStart? =
        if (held()) null else MainPages.cropperStart(group(slot), per, arrays.rotation, arrays.crops, cropAllPages)

    fun selectedSlots(): List<Int> {
        val order = order()
        val chosen = selection
        if (order.isIdentity) return chosen.indices
        return (0 until count).filter { order.group(it) in chosen }
    }

    fun savedSelection(): LongArray {
        heading?.let { spot ->
            val chosen = spot.selected.orEmpty()
            return PageSelection.of((chosen.maxOrNull() ?: -1) + 1, chosen).toLongArray()
        }
        val order = if (dragging) Order(NO_DRAG, NO_DRAG, slotsBeforeDrag) else order()
        val chosen = selection
        if (order.isIdentity) return chosen.toLongArray()
        return PageSelection.of(count, (0 until count).filter { order.group(it) in chosen }).toLongArray()
    }

    fun savedSpot(live: MainScreenSaved.Spot?): MainScreenSaved.Spot? {
        val spot = heading ?: return live
        return MainScreenSaved.Spot(spot.first ?: MainScreenSaved.NO_POSITION, spot.offset, live?.rootScroll ?: MainScreenSaved.NO_POSITION)
    }

    internal fun headTo(spot: MainListSpot) {
        heading = spot
    }

    internal fun headTo(reload: MainReload, current: MainListSpot): MainListSpot {
        val spot = when {
            reload.first != null -> MainListSpot(reload.first, reload.offset, reload.selected)
            reload.restorePrevious && current.first != null -> MainListSpot(current.first, current.offset, reload.selected)
            else -> MainListSpot(null, 0, reload.selected)
        }
        heading = spot
        return spot
    }

    fun reached(spot: MainListSpot) {
        if (heading === spot) heading = null
    }

    internal fun select(slot: Int, checked: Boolean) {
        selection = selection.with(group(slot), checked)
    }

    fun toggle(slot: Int) {
        if (held()) return
        select(slot, !isSelected(slot))
        shell.showButtons()
    }

    fun toggleAll() {
        if (held()) return
        selectAll(!buttons.allSelected)
        shell.showButtons()
    }

    internal fun selectAll(checked: Boolean): List<Int> {
        val order = order()
        val chosen = selection
        val all = 0 until count
        val groups = cells.groups
        val changed = all.filter { (order.group(it) in chosen) != checked }
        selection = if (checked) PageSelection.of(groups, all.map(order::group)) else PageSelection.none(groups)
        return changed
    }

    fun restoreSelection(indices: Set<Int>): List<Int> {
        val all = 0 until count
        val applied = indices.filter { it in all }
        selection = PageSelection.of(cells.groups, selection.indices + groups(applied))
        return applied
    }

    fun removeSelected(): List<Int> {
        val order = order()
        val chosen = selection
        val all = 0 until count
        val removed = all.filter { order.group(it) in chosen }
        if (removed.isEmpty()) return removed
        val kept = all.map(order::group).filter { it !in chosen }
        slots = kept.toIntArray()
        selection = PageSelection.none(cells.groups)
        return removed.reversed()
    }

    fun clear() {
        cells = MainListCells.EMPTY
        slots = null
        selection = PageSelection.none(0)
    }

    fun reloadStarted() {
        reloading = true
    }

    fun loaded(cells: MainListCells) {
        this.cells = cells
        slots = null
        selection = PageSelection.none(cells.groups)
        reloading = false
    }

    suspend fun loadedWithArrays(cells: MainListCells, current: () -> Boolean): Boolean {
        awaitArrays()
        if (!current()) return false
        loaded(cells)
        return true
    }

    val arraysArrived: Boolean
        get() = arrivals == null

    suspend fun awaitArrays() {
        arrivals?.await()
    }

    fun arraysReading(): Int {
        arrivals = CompletableDeferred()
        return arraysVersion
    }

    fun arraysRead(version: Int, arrays: PageArrays?) {
        if (arrays != null && version == arraysVersion) arraysLoaded(arrays)
        val waiting = arrivals
        arrivals = null
        waiting?.complete(Unit)
    }

    fun dragStarted() {
        dragging = true
        dragFrom = NO_DRAG
        dragTo = NO_DRAG
        pendingOrder = null
        slotsBeforeDrag = slots
    }

    fun dragMoved(from: Int, to: Int) {
        if (dragFrom == NO_DRAG) dragFrom = from
        dragTo = to
    }

    fun dragEnded(): Boolean {
        val changed = dragFrom != NO_DRAG && dragFrom != dragTo
        if (changed) {
            val order = order()
            val ordered = IntArray(count) { order.group(it) }
            slots = ordered
            pendingOrder = ordered.toList()
        }
        dragFrom = NO_DRAG
        dragTo = NO_DRAG
        if (!changed) dragging = false
        return changed
    }

    fun takeReorder(): List<Int>? {
        val order = pendingOrder
        pendingOrder = null
        return order
    }

    fun dragFinished() {
        pendingOrder = null
        slotsBeforeDrag = null
        dragging = false
    }

    fun dragRefused() {
        slots = slotsBeforeDrag
        dragFinished()
    }

    fun arraysLoaded(arrays: PageArrays) {
        replaceArrays(arrays)
    }

    fun applied(arrays: PageArrays, defaultPosition: Int, built: NupConfig?) {
        replaceArrays(arrays)
        this.defaultPosition = defaultPosition
        this.built = built
    }

    fun arraysCleared() {
        replaceArrays(EMPTY_ARRAYS)
        heading = null
    }

    fun workspaceCleared() {
        replaceArrays(EMPTY_ARRAYS)
        built = null
        heading = null
    }

    fun resetPositions(position: Int) {
        defaultPosition = position
        replaceArrays(PageArrays(arrays.rotation, IntArray(arrays.position.size) { position }, arrays.crops))
        shell.showButtons()
    }

    private fun replaceArrays(arrays: PageArrays) {
        this.arrays = arrays
        arraysVersion++
    }

    private fun order(): Order = Order(dragFrom, dragTo, slots)

    private fun selectedGroups(): List<Int> {
        val chosen = selection
        val slots = slots ?: return chosen.indices
        return slots.filter { it in chosen }
    }

    private class Order(private val from: Int, private val to: Int, private val slots: IntArray?) {
        val isIdentity: Boolean
            get() = from == NO_DRAG && slots == null

        fun group(slot: Int): Int {
            val moved = if (from == NO_DRAG) slot else MainPages.groupAt(slot, from, to)
            return slots?.getOrNull(moved) ?: moved
        }
    }

    private fun markOf(groups: List<Int>): Int =
        MainPages.positionMark(MainPages.positionsOf(groups, per, arrays.position, defaultPosition), defaultPosition)

    private class AllMark(
        val arrays: PageArrays,
        val slots: IntArray?,
        val count: Int,
        val per: Int,
        val defaultPosition: Int,
        val mark: Int
    )

    private companion object {
        const val NO_DRAG = -1
        val EMPTY_ARRAYS = PageArrays(IntArray(0), IntArray(0), emptyMap())
    }
}
