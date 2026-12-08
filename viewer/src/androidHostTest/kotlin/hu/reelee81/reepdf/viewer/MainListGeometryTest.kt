package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainListGeometryTest {
    @Test
    fun theHeaderSplitsLikeTheOldWeightedRowMeasuredOnThePoco() {
        val spans = MainListGeometry.headerSpans(992, 88, 55)
        assertEquals(listOf(143, 278, 333, 469, 524, 659, 714, 849), spans.flatMap { listOf(it.left, it.right) })
    }

    @Test
    fun aTooNarrowHeaderGivesEmptySpans() {
        assertEquals(listOf(0, 0, 0, 0), MainListGeometry.headerSpans(200, 88, 55).map { it.width })
    }

    @Test
    fun theVisibleRangeCountsEveryCellThatReachesIntoTheListBetweenItsPaddings() {
        val boxes = rows(firstLine = 0, lines = 4, top = -300)
        assertRange(0..5, boxes, END)
        assertRange(2..7, rows(firstLine = 0, lines = 4, top = -LINE), END)
        assertRange(0..3, rows(firstLine = 0, lines = 4, top = 0), LINE * 2)
        assertNull(MainListGeometry.visible(emptyList(), END))
    }

    @Test
    fun revealingAFullyVisibleCellScrollsNothing() {
        assertNull(MainListGeometry.reveal(3, rows(firstLine = 0, lines = 3, top = 0), END, COLUMNS, LINE))
    }

    @Test
    fun revealingACellCutAtTheTopBringsItsLineToTheTop() {
        assertTarget(index = 4, offset = 0, MainListGeometry.reveal(5, rows(firstLine = 2, lines = 3, top = -10), END, COLUMNS, LINE))
    }

    @Test
    fun revealingACellCutAtTheBottomBringsItsLineToTheBottom() {
        assertTarget(index = 0, offset = 527, MainListGeometry.reveal(5, rows(firstLine = 0, lines = 3, top = 0), END, COLUMNS, LINE))
    }

    @Test
    fun revealingACellThatIsNotLaidOutScrollsTheShortestWay() {
        val boxes = rows(firstLine = 4, lines = 3, top = 0)
        assertTarget(index = 2, offset = 0, MainListGeometry.reveal(3, boxes, END, COLUMNS, LINE))
        assertTarget(index = 16, offset = 527, MainListGeometry.reveal(20, boxes, END, COLUMNS, LINE))
    }

    @Test
    fun aCellTallerThanTheListGoesToTheTop() {
        assertTarget(index = 0, offset = 0, MainListGeometry.reveal(1, rows(firstLine = 0, lines = 1, top = 0), LINE - 1, COLUMNS, LINE))
    }

    @Test
    fun theScrollAndItsEndCountWholeLinesAndBothPaddings() {
        assertEquals(1090 + 20, MainListGeometry.scrolled(4, 20, COLUMNS, LINE))
        assertEquals(6 + 20 * LINE + 41 - VIEWPORT, MainListGeometry.maxScroll(39, COLUMNS, LINE, VIEWPORT, 6, 41))
        assertEquals(0, MainListGeometry.maxScroll(2, COLUMNS, LINE, VIEWPORT, 6, 41))
    }

    @Test
    fun theThumbKeepsTheOldSizeAndShrinksOnlyOnATooShortTrack() {
        assertSize(49, 74, MainListGeometry.thumbSize(TRACK, ASPECT))
        assertSize(25, 38, MainListGeometry.thumbSize(MainListTrack(11, 19, 49, 60), ASPECT))
    }

    @Test
    fun theThumbMovesAlongTheTrackWithTheScroll() {
        assertEquals(48, MainListGeometry.thumbCenter(TRACK, ASPECT, scrolled = 0, maxScroll = 1000))
        assertEquals(48 + 529, MainListGeometry.thumbCenter(TRACK, ASPECT, scrolled = 500, maxScroll = 1000))
        assertEquals(48 + 1059, MainListGeometry.thumbCenter(TRACK, ASPECT, scrolled = 1000, maxScroll = 1000))
        assertEquals(48, MainListGeometry.thumbCenter(TRACK, ASPECT, scrolled = 0, maxScroll = 0))
    }

    @Test
    fun theThumbSitsSevenDpFromTheRightAndFourFromTheTop() {
        val thumb = MainListGeometry.thumb(TRACK, ASPECT, viewWidth = 992, center = 48)
        assertEquals(listOf(924, 11, 49, 74), listOf(thumb.left, thumb.top, thumb.width, thumb.height))
    }

    @Test
    fun aTouchOnTheThumbIncludesItsEdges() {
        assertTrue(MainListGeometry.onThumb(TRACK, ASPECT, 992, 48, 924f, 11f))
        assertTrue(MainListGeometry.onThumb(TRACK, ASPECT, 992, 48, 973f, 85f))
        assertFalse(MainListGeometry.onThumb(TRACK, ASPECT, 992, 48, 923f, 40f))
        assertFalse(MainListGeometry.onThumb(TRACK, ASPECT, 992, 48, 950f, 86f))
    }

    @Test
    fun draggingTheThumbJumpsToWholeLinesAndClampsAtTheTrackEnds() {
        assertDrag(48, index = 0, offset = 0, MainListGeometry.dragTarget(TRACK, ASPECT, 20f, 10_000, COLUMNS, LINE, 40))
        assertDrag(577, index = 18, offset = 95, MainListGeometry.dragTarget(TRACK, ASPECT, 577.5f, 10_000, COLUMNS, LINE, 40))
        assertDrag(1107, index = 36, offset = 10_000 - 18 * LINE, MainListGeometry.dragTarget(TRACK, ASPECT, 2000f, 10_000, COLUMNS, LINE, 40))
    }

    @Test
    fun aDraggedCellChecksForTargetsOnlyAfterHalfItsSize() {
        val cell = MainListBox(0, 39, 6, 457, LINE)
        assertFalse(MainListGeometry.moved(cell, 39, 6 + 272))
        assertTrue(MainListGeometry.moved(cell, 39, 6 + 273))
        assertTrue(MainListGeometry.moved(cell, 39 + 229, 6))
    }

    @Test
    fun theSwapTargetsAreTheTouchedCellsNearestFirst() {
        val grid = grid()
        val targets = MainListGeometry.swapTargets(grid[0], grid, 39, 306)
        assertEquals(listOf(2, 3, 1), targets.map { it.index })
    }

    @Test
    fun aCellMovesOnlyWhenItsEdgePassedTheTargetEdge() {
        val grid = grid()
        assertNull(MainListGeometry.dropTarget(grid[0], MainListGeometry.swapTargets(grid[0], grid, 39, 306), 39, 306))
        val target = MainListGeometry.dropTarget(grid[0], MainListGeometry.swapTargets(grid[0], grid, 39, 566), 39, 566)
        assertEquals(2, target?.index)
        val back = MainListGeometry.dropTarget(grid[3], MainListGeometry.swapTargets(grid[3], grid, 30, 551), 30, 551)
        assertEquals(2, back?.index)
    }

    @Test
    fun aDragBeyondTheListLooksForTargetsAtItsEdge() {
        assertDragTop(300, y = 300)
        assertDragTop(6 + 1 - LINE, y = 6 + 1 - LINE)
        assertDragTop(VIEWPORT - 41 - 1, y = VIEWPORT - 41 - 1)
        assertDragTop(VIEWPORT - 41 - 1, y = 2000)
        assertDragTop(6 + 1 - LINE, y = -1500)
    }

    @Test
    fun theListScrollsOnlyWhileTheCellStandsOutTowardsTheDrag() {
        assertOverflow(-6, y = 0, dy = -10f)
        assertOverflow(0, y = 100, dy = -10f)
        assertOverflow(131, y = 700, dy = 10f)
        assertOverflow(0, y = 700, dy = 0f)
        assertOverflow(0, y = 0, dy = 10f)
    }

    @Test
    fun theEdgeScrollKeepsTheOldSpeedCurve() {
        assertStep(1, overflow = 131, elapsedMs = 0)
        assertStep(1, overflow = 131, elapsedMs = 1000)
        assertStep(24, overflow = 131, elapsedMs = 1800)
        assertStep(41, overflow = 131, elapsedMs = 2500)
        assertStep(55, overflow = 600, elapsedMs = 2500)
        assertStep(-1, overflow = -6, elapsedMs = 0)
        assertStep(-2, overflow = -6, elapsedMs = 2500)
    }

    private fun rows(firstLine: Int, lines: Int, top: Int): List<MainListBox> =
        (0 until lines).flatMap { line ->
            (0 until COLUMNS).map { column ->
                MainListBox((firstLine + line) * COLUMNS + column, column * 457, top + line * LINE, 457, LINE)
            }
        }

    private fun grid(): List<MainListBox> = listOf(
        MainListBox(0, 39, 6, 457, LINE),
        MainListBox(1, 496, 6, 457, LINE),
        MainListBox(2, 39, 551, 457, LINE),
        MainListBox(3, 496, 551, 457, LINE)
    )

    private fun assertRange(expected: IntRange, boxes: List<MainListBox>, end: Int) =
        assertEquals(expected, MainListGeometry.visible(boxes, end))

    private fun assertTarget(index: Int, offset: Int, actual: MainListTarget?) {
        assertEquals(listOf(index, offset), actual?.let { listOf(it.index, it.offset) })
    }

    private fun assertSize(width: Int, height: Int, actual: Pair<Int, Int>) = assertEquals(width to height, actual)

    private fun assertDrag(center: Int, index: Int, offset: Int, actual: Pair<Int, MainListTarget>) {
        assertEquals(center, actual.first)
        assertTarget(index, offset, actual.second)
    }

    private fun assertDragTop(expected: Int, y: Int) =
        assertEquals(expected, MainListGeometry.dragTop(y, LINE, 6, VIEWPORT, 41))

    private fun assertOverflow(expected: Int, y: Int, dy: Float) =
        assertEquals(expected, MainListGeometry.edgeOverflow(y, dy, LINE, 6, VIEWPORT, 41))

    private fun assertStep(expected: Int, overflow: Int, elapsedMs: Long) =
        assertEquals(expected, MainListGeometry.edgeScroll(55, LINE, overflow, elapsedMs))

    private companion object {
        const val COLUMNS = 2
        const val LINE = 545
        const val VIEWPORT = 1155
        const val END = VIEWPORT - 6 - 41
        const val ASPECT = 1.5f
        val TRACK = MainListTrack(11, 19, 49, VIEWPORT)
    }
}
