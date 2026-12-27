package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ViewerSelection(private val scope: CoroutineScope) {
    data class Anchor(val page: Int, val point: ViewerTextPoint?)

    data class Range(val first: Anchor, val last: Anchor) {
        val pages: IntRange
            get() = minOf(first.page, last.page)..maxOf(first.page, last.page)
    }

    enum class Handle { START, END, CARET }

    private data class Part(val from: ViewerTextPoint?, val to: ViewerTextPoint?)

    private data class Held(val page: Int, val middle: ViewerTextPoint, val along: ViewerTextPoint, val lineHeight: Float, val lift: Float)

    private class End(var anchor: Anchor, var index: Int) {
        fun moveTo(page: Int, point: ViewerTextPoint, index: Int) {
            anchor = Anchor(page, point)
            this.index = index
        }
    }

    private class ShownEnd(val place: ViewerTextEnd, val end: End) {
        fun handleOn(page: Int) = ViewerTextHandle(page, place.corner.x, place.corner.y, place.height, place.along, place.isAhead)
    }

    private class Shown(val part: Part, val highlight: ViewerTextHighlight, low: End, high: End) {
        val start = highlight.start?.let { ShownEnd(it, low) }
        val end = highlight.end?.let { ShownEnd(it, high) }
    }

    private class Hold(val fixed: End, val moving: End, val lift: Float)

    private class DragTarget(val hold: Hold, val page: Int, val point: ViewerTextPoint)

    private var document: ViewerDocument? = null
    private var wanted by mutableStateOf(IntRange.EMPTY)
    private val shown = mutableStateMapOf<Int, Shown>()
    private val fetching = HashMap<Int, Pair<Part, Job>>()
    private var wordJob: Job? = null
    private var pageJob by mutableStateOf<Job?>(null)
    private var pressedAt by mutableStateOf<Int?>(null)
    private var dragJob: Job? = null
    private val dragTargets = ArrayDeque<DragTarget>()
    private var hold: Hold? = null
    private var ends: Pair<End, End>? = null

    var first by mutableStateOf<Anchor?>(null)
        private set
    var last by mutableStateOf<Anchor?>(null)
        private set
    var dragged by mutableStateOf<Handle?>(null)
        private set
    private var held by mutableStateOf<Held?>(null)
    private var finger by mutableStateOf<Anchor?>(null)
    var askedCount by mutableIntStateOf(0)
        private set
    var madeCount by mutableIntStateOf(0)
        private set

    val isActive: Boolean
        get() = first != null && last != null

    val isChanging: Boolean
        get() = dragged != null || pageJob != null || wordJob?.isActive == true

    val showsMenu: Boolean
        get() = isActive && dragged == null && pageJob == null && pressedAt.let { it == null || it == madeCount }

    val range: Range?
        get() {
            val a = first ?: return null
            val b = last ?: return null
            return Range(a, b)
        }

    val pages: IntRange
        get() = range?.pages ?: IntRange.EMPTY

    fun highlightOf(page: Int): ViewerTextHighlight? = visibleOn(page)?.highlight

    fun rectanglesOf(page: Int): FloatArray? = highlightOf(page)?.rectangles

    fun attach(document: ViewerDocument?) {
        clear()
        this.document = document
    }

    fun selectWord(page: Int, point: ViewerTextPoint, tolerance: Float) {
        val doc = document ?: return
        askedCount += 1
        wordJob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val span = try {
                doc.word(page, point, tolerance)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            val start = span.highlight.start ?: return@launch
            val end = span.highlight.end ?: return@launch
            begin(page, End(Anchor(page, start.anchor), start.index), End(Anchor(page, end.anchor), end.index), span.highlight)
        }
        wordJob = job
        job.start()
    }

    fun selectAll(page: Int) {
        val doc = document ?: return
        askedCount += 1
        wordJob?.cancel()
        pageJob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val found = highlight(doc, page, Part(null, null))
            pageJob = null
            begin(page, End(Anchor(page, null), 0), End(Anchor(page, null), Int.MAX_VALUE), found)
        }
        pageJob = job
        job.start()
    }

    private fun begin(page: Int, low: End, high: End, highlight: ViewerTextHighlight) {
        forget()
        put(low, high)
        madeCount += 1
        shown[page] = Shown(Part(low.anchor.point, high.anchor.point), highlight, low, high)
        refresh()
    }

    fun pressed() {
        pressedAt = madeCount
    }

    fun released() {
        pressedAt = null
    }

    fun isWholePage(page: Int): Boolean = first == Anchor(page, null) && last == Anchor(page, null)

    fun clear() {
        wordJob?.cancel()
        wordJob = null
        forget()
    }

    fun onVisible(pages: IntRange) {
        wanted = pages
        refresh()
    }

    fun startHandle(): ViewerTextHandle? = shownEnd(Handle.START)?.let { (page, side) -> side.handleOn(page) }

    fun endHandle(): ViewerTextHandle? = shownEnd(Handle.END)?.let { (page, side) -> side.handleOn(page) }

    fun beginDrag(handle: Handle, lift: Float = 0f): Boolean {
        val a = first ?: return false
        val b = last ?: return false
        val (start, end) = if (a.page == b.page) {
            val page = visibleOn(a.page) ?: return false
            val from = page.start ?: return false
            val to = page.end ?: return false
            if (page.part == partOn(a.page)) {
                for (side in listOf(from, to)) if (side.end.anchor.point == null) side.end.moveTo(a.page, side.place.anchor, side.place.index)
            }
            from.end to to.end
        } else {
            endsInOrder() ?: return false
        }
        wordJob?.cancel()
        dropPage()
        hold = if (handle == Handle.START) Hold(fixed = end, moving = start, lift) else Hold(fixed = start, moving = end, lift)
        dragged = handle
        held = heldEnd(handle, lift)
        return true
    }

    fun dragTo(page: Int, point: ViewerTextPoint) {
        val current = hold ?: return
        val doc = document ?: return
        if (dragTargets.lastOrNull()?.hold?.moving === current.moving) dragTargets.removeLast()
        dragTargets.addLast(DragTarget(current, page, point))
        finger = Anchor(page, point)
        if (dragJob?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            while (true) {
                val target = dragTargets.removeFirstOrNull() ?: break
                val caret = try {
                    doc.caret(target.page, target.point)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val taken = target.hold
                taken.moving.moveTo(target.page, caret?.point ?: target.point, caret?.index ?: taken.moving.index)
                put(taken.fixed, taken.moving)
                hold?.takeIf { it.moving === taken.moving }?.let { current ->
                    held = caret?.let { Held(target.page, it.middle, it.along, it.lineHeight, current.lift) }
                }
                refresh()
            }
            dragJob = null
            settle()
        }
        dragJob = job
        job.start()
    }

    fun endDrag() {
        hold = null
        held = null
        finger = null
        settle()
    }

    private fun settle() {
        if (hold == null && dragJob?.isActive != true && fetching.keys.none { it in wanted }) dragged = null
    }

    private fun put(first: End, last: End) {
        ends = first to last
        this.first = first.anchor
        this.last = last.anchor
    }

    private fun endsInOrder(): Pair<End, End>? = ends?.let { (a, b) -> if (compareValuesBy(a, b, { it.anchor.page }, { it.index }) <= 0) a to b else b to a }

    internal fun heldText(): ViewerHeldText? {
        val (page, middle, along, lineHeight, lift) = held ?: return null
        val aim = finger?.takeIf { it.page == page }?.point ?: middle
        val wanted = (aim.x - middle.x) * along.x + (aim.y - middle.y) * along.y
        val near = wanted.coerceIn(-lineHeight / 2, lineHeight / 2)
        val center = ViewerTextPoint(middle.x + along.x * near, middle.y + along.y * near)
        return ViewerHeldText(page, center, along, abs(wanted - near), lineHeight, lift)
    }

    internal fun handleOf(kind: Handle): ViewerTextHandle? = when (kind) {
        Handle.START -> startHandle()
        Handle.END -> endHandle()
        Handle.CARET -> null
    }

    private fun visibleOn(page: Int): Shown? = shown[page]?.takeIf { page in wanted }

    private fun shownEnd(handle: Handle): Pair<Int, ShownEnd>? {
        for (page in if (handle == Handle.START) pages else pages.reversed()) {
            val there = shown[page] ?: return null
            val side = (if (handle == Handle.START) there.start else there.end) ?: continue
            return if (page in wanted) page to side else null
        }
        return null
    }

    private fun heldEnd(handle: Handle, lift: Float): Held? {
        val (page, side) = shownEnd(handle) ?: return null
        val place = side.place
        return Held(page, place.point, ViewerTextPoint(place.along.x, place.along.y), place.height, lift)
    }

    suspend fun copyText(range: Range? = this.range): String? {
        val doc = document ?: return ""
        val pages = range?.pages ?: return ""
        if (pages.last - pages.first + 1 > MAX_COPY_PAGES) return null
        val text = StringBuilder()
        for (page in pages) {
            val part = partOn(page, range) ?: continue
            val piece = try {
                doc.copy(page, part.from, part.to)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (document !== doc) return ""
                ""
            }
            if (page > pages.first) text.append('\n')
            text.append(piece)
            if (text.length > MAX_COPY_CHARS) return null
        }
        return text.toString()
    }

    private fun partOn(page: Int, range: Range? = this.range): Part? {
        val (a, b) = range ?: return null
        val (low, high) = if (a.page <= b.page) a to b else b to a
        if (page < low.page || page > high.page) return null
        return Part(if (page == low.page) low.point else null, if (page == high.page) high.point else null)
    }

    private fun refresh() {
        val needed = needed()
        shown.keys.filter { it !in needed }.forEach(shown::remove)
        val iterator = fetching.entries.iterator()
        while (iterator.hasNext()) {
            val (page, request) = iterator.next()
            if (page !in needed || partOn(page) != request.first) {
                request.second.cancel()
                iterator.remove()
            }
        }
        val doc = document ?: return
        for (page in needed) {
            val part = partOn(page) ?: continue
            if (shown[page]?.part == part || fetching[page]?.first == part) continue
            fetch(doc, page, part)
        }
        settle()
    }

    private fun needed(): Set<Int> = pages.let { range ->
        val ends = listOf(range, range.reversed()).mapNotNull { end -> end.firstOrNull { it in wanted || !isKnownBlank(it) } }
        (wanted + ends + shown.keys.filter(::isKnownBlank)).filterTo(LinkedHashSet()) { it in range }
    }

    private fun isKnownBlank(page: Int): Boolean = shown[page]?.let { it.start == null && it.part == partOn(page) } == true

    private fun fetch(doc: ViewerDocument, page: Int, part: Part) {
        val (low, high) = endsInOrder() ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val found = highlight(doc, page, part)
            fetching.remove(page)
            if (partOn(page) == part) shown[page] = Shown(part, found, low, high)
            refresh()
        }
        fetching[page] = part to job
        job.start()
    }

    private suspend fun highlight(doc: ViewerDocument, page: Int, part: Part): ViewerTextHighlight = try {
        doc.highlight(page, part.from, part.to)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ViewerTextHighlight.NONE
    }

    private fun dropPage() {
        pageJob?.cancel()
        pageJob = null
    }

    private fun forget() {
        dropPage()
        dragJob?.cancel()
        dragJob = null
        dragTargets.clear()
        fetching.values.forEach { it.second.cancel() }
        fetching.clear()
        shown.clear()
        hold = null
        ends = null
        held = null
        finger = null
        dragged = null
        first = null
        last = null
    }

    companion object {
        const val MAX_COPY_PAGES = 1_000
        const val MAX_COPY_CHARS = 100_000
    }
}
