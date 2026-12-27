package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred

internal fun readingIndex(point: ViewerTextPoint): Int = point.y.roundToInt() * 10_000 + point.x.roundToInt()

internal fun uprightCaret(point: ViewerTextPoint) = ViewerTextCaret(point, point, ViewerTextPoint(1f, 0f), 10f, readingIndex(point))

internal fun uprightHighlight(rectangles: FloatArray, from: ViewerTextPoint? = null, to: ViewerTextPoint? = null): ViewerTextHighlight {
    if (rectangles.isEmpty()) return ViewerTextHighlight.NONE
    val first = ViewerTextRectangles.rect(rectangles, 0)
    val last = ViewerTextRectangles.rect(rectangles, ViewerTextRectangles.count(rectangles) - 1)
    val start = from ?: ViewerTextPoint(first.left, (first.top + first.bottom) / 2)
    val end = to ?: ViewerTextPoint(last.right, (last.top + last.bottom) / 2)
    return ViewerTextHighlight(
        rectangles,
        ViewerTextEnd(
            point = start,
            corner = ViewerTextPoint(first.left, first.bottom),
            along = LineDirection.RIGHT,
            height = first.height,
            isAhead = false,
            anchor = start,
            index = readingIndex(start)
        ),
        ViewerTextEnd(
            point = end,
            corner = ViewerTextPoint(last.right, last.bottom),
            along = LineDirection.RIGHT,
            height = last.height,
            isAhead = true,
            anchor = end,
            index = readingIndex(end)
        )
    )
}

internal fun uprightWord(from: ViewerTextPoint, to: ViewerTextPoint, rectangles: FloatArray) =
    ViewerTextSpan(from, to, uprightHighlight(rectangles, from, to))

internal fun upright(corner: Offset, kind: ViewerSelection.Handle) = ViewerHandlePlace(corner, LineDirection.RIGHT, ViewerHandleHang.of(kind))

internal fun ViewerState.handleAnchor(kind: ViewerSelection.Handle): Offset? = handlePlace(kind)?.corner

internal class FakeTextDocument(override val pageCount: Int) : ViewerDocument {
    val calls = mutableListOf<String>()
    var hitCounts: (Int) -> Int = { 0 }
    var boxCounts: (Int) -> Int = { hitCounts(it) }
    var failingPages: Set<Int> = emptySet()
    var blankPages: Set<Int> = emptySet()
    var gated = false
    var caretGated = false
    var highlightGate: CompletableDeferred<Unit>? = null
    var wordGate: CompletableDeferred<Unit>? = null
    var pageGates: Map<Int, CompletableDeferred<Unit>> = emptyMap()
    var turned: TurnedText? = null
    var lines: TextLines? = null
    var words: (Int, ViewerTextPoint) -> ViewerTextSpan? = { _, _ -> null }
    var carets: (Int, ViewerTextPoint) -> ViewerTextPoint? = { _, _ -> null }
    var caretLines: (ViewerTextPoint) -> ViewerTextCaret = ::uprightCaret
    val caretCalls = mutableListOf<String>()
    var pageTexts: (Int) -> String = { "p$it" }
    var boxShift = 0f
    private val gates = ArrayDeque<CompletableDeferred<Unit>>()

    var counting = false
        private set

    var releases = 0
        private set

    val waiting: Int
        get() = gates.size

    fun openGate() {
        gates.removeFirst().complete(Unit)
    }

    override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { 100f }, FloatArray(pageCount) { 200f })

    override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int) = ViewerRender.Aborted

    override suspend fun renderTiles(tiles: List<ViewerTile>) = ViewerTilesRender.Aborted

    override suspend fun count(page: Int, query: String): Int {
        calls += "count $page $query"
        counting = true
        if (gated) CompletableDeferred<Unit>().also(gates::addLast).await()
        if (page in failingPages) throw IllegalStateException("broken page")
        return hitCounts(page)
    }

    override fun releaseCount() {
        counting = false
        releases++
    }

    override suspend fun search(page: Int, query: String): ViewerTextHits {
        calls += "search $page $query"
        if (page in failingPages) throw IllegalStateException("broken page")
        val count = boxCounts(page)
        val rectangles = FloatArray(count * ViewerTextHits.RECT_SIZE)
        for (hit in 0 until count) {
            val offset = hit * ViewerTextHits.RECT_SIZE
            rectangles[offset] = 10f * hit
            rectangles[offset + 1] = 20f
            rectangles[offset + 2] = 10f * hit + 5f
            rectangles[offset + 3] = 30f
        }
        return ViewerTextHits(rectangles, IntArray(count + 1) { it })
    }

    override suspend fun word(page: Int, point: ViewerTextPoint, tolerance: Float): ViewerTextSpan? {
        calls += "word $page"
        wordGate?.await()
        return turned?.word() ?: lines?.word() ?: words(page, point)
    }

    override suspend fun caret(page: Int, point: ViewerTextPoint): ViewerTextCaret? {
        caretCalls += "caret $page ${point.short()}"
        if (caretGated) CompletableDeferred<Unit>().also(gates::addLast).await()
        if (page in blankPages) return null
        return turned?.caret(point) ?: lines?.caret(point) ?: carets(page, point)?.let(caretLines)
    }

    override suspend fun highlight(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?): ViewerTextHighlight {
        calls += "highlight $page ${from.short()} ${to.short()}"
        (pageGates[page] ?: highlightGate)?.await()
        if (page in failingPages) throw IllegalStateException("broken page")
        if (page in blankPages) return ViewerTextHighlight.NONE
        turned?.let { return it.highlight(from, to) }
        lines?.let { return it.highlight(from, to) }
        val (left, right) = listOf(from?.x ?: 0f, to?.x ?: 100f).sorted()
        return uprightHighlight(
            floatArrayOf(left, 10f + boxShift, right, 20f + boxShift),
            ViewerTextPoint(left, 15f),
            ViewerTextPoint(right, 15f)
        )
    }

    override suspend fun baselines(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = FloatArray(0)

    override suspend fun copy(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?): String {
        calls += "copy $page ${from.short()} ${to.short()}"
        return pageTexts(page)
    }

    override suspend fun text(page: Int): String {
        calls += "text $page"
        return "text $page"
    }

    override fun release(image: ViewerImage) = Unit

    override fun trimMemory() = Unit

    override fun close() = Unit

    private fun ViewerTextPoint?.short() = if (this == null) "null" else "$x,$y"
}

internal val SELECTION_HANDLES = setOf(ViewerSelection.Handle.START, ViewerSelection.Handle.END)
internal val CARET_HANDLE = setOf(ViewerSelection.Handle.CARET)
