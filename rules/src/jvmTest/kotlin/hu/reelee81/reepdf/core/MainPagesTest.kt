package hu.reelee81.reepdf.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainPagesTest {
    @Test
    fun aGroupHoldsRowsTimesColumnsClampedToTheFieldRange() {
        assertPer(1, rows = 1, columns = 1)
        assertPer(4, rows = 2, columns = 2)
        assertPer(6, rows = 3, columns = 2)
        assertPer(10_000, rows = 100, columns = 100)
        assertPer(5, rows = 0, columns = 5)
        assertPer(100, rows = 150, columns = 1)
    }

    @Test
    fun theOldPerGroupFormulaGaveTheSameForEveryFieldValue() {
        for (rows in 1..100) {
            for (columns in 1..100) {
                assertPer(rows.coerceAtLeast(1) * columns.coerceAtLeast(1), rows, columns)
            }
        }
    }

    @Test
    fun theGroupCountRoundsTheLastGroupUp() {
        assertGroups(8, totalPages = 8, per = 1)
        assertGroups(5, totalPages = 9, per = 2)
        assertGroups(1, totalPages = 1, per = 4)
        assertGroups(0, totalPages = 0, per = 1)
        assertGroups(2, totalPages = 101, per = 100)
    }

    @Test
    fun theLabelCountsGroupsFromOne() {
        assertLabel("1/8", group = 0, groups = 8)
        assertLabel("5/5", group = 4, groups = 5)
        assertLabel("30000/30000", group = 29_999, groups = 30_000)
    }

    @Test
    fun theCellSizeIsTheFirstPageOfTheGroupOrTheFallback() {
        val sizes = PageSizes(floatArrayOf(595f, 595f, 842f), floatArrayOf(842f, 842f, 595f))
        assertCellSize(595f to 842f, group = 0, per = 1, totalPages = 3, sizes = sizes)
        assertCellSize(842f to 595f, group = 2, per = 1, totalPages = 3, sizes = sizes)
        assertCellSize(842f to 595f, group = 1, per = 2, totalPages = 3, sizes = sizes)
        assertCellSize(FALLBACK, group = 2, per = 2, totalPages = 3, sizes = sizes)
        assertCellSize(FALLBACK, group = 3, per = 1, totalPages = 3, sizes = sizes)
        assertCellSize(FALLBACK, group = 2, per = 1, totalPages = 2, sizes = sizes)
    }

    @Test
    fun positionsCollectEveryPageOfTheGroups() {
        val positions = intArrayOf(5, 1, 9, 1, 5)
        assertPositions(emptySet(), emptyList(), per = 2, positions = positions)
        assertPositions(setOf(5, 1), listOf(0), per = 2, positions = positions)
        assertPositions(setOf(5, 1, 9), listOf(0, 1), per = 2, positions = positions)
        assertPositions(setOf(5), listOf(2), per = 2, positions = positions)
        assertPositions(setOf(DEFAULT), listOf(3), per = 2, positions = positions)
        assertPositions(setOf(9, DEFAULT), listOf(2, 7), per = 1, positions = positions)
        assertPositions(setOf(5), listOf(0), per = 1, positions = intArrayOf(0))
        assertPositions(setOf(5), listOf(0), per = 1, positions = intArrayOf(12))
    }

    @Test
    fun theIconIsTheOnePositionTheMixedOneOrTheDefault() {
        assertMark(DEFAULT, emptySet())
        assertMark(9, setOf(9))
        assertMark(MainPages.MIXED_POSITION, setOf(5, 1))
    }

    @Test
    fun theMainPositionButtonLooksAtTheSelectionOrAtEveryGroup() {
        assertTargets(listOf(0, 1, 2, 3), selected = emptyList(), groups = 4)
        assertTargets(listOf(1, 3), selected = listOf(1, 3), groups = 4)
        assertTargets(emptyList(), selected = emptyList(), groups = 0)
    }

    @Test
    fun aGroupIsCroppedWhenAnyOfItsPagesIs() {
        val crops = mapOf(5 to CROP)
        assertCropped(false, group = 0, per = 1, crops = emptyMap())
        assertCropped(true, group = 5, per = 1, crops = crops)
        assertCropped(false, group = 4, per = 1, crops = crops)
        assertCropped(true, group = 2, per = 2, crops = crops)
        assertCropped(false, group = 1, per = 2, crops = crops)
        assertCropped(false, group = 10, per = 1, crops = crops)
    }

    @Test
    fun theCropperStartsAtTheFirstPageOfTheGroup() {
        val rotation = intArrayOf(0, 0, 1, 3)
        val crops = mapOf(2 to CROP)
        assertCropper(group = 1, per = 2, rotation = rotation, crops = crops, allPages = false, firstPage = 2, quarterTurns = 1)
        assertCropper(group = 3, per = 1, rotation = rotation, crops = crops, allPages = true, firstPage = 3, quarterTurns = 3)
        assertCropper(group = 5, per = 1, rotation = rotation, crops = crops, allPages = false, firstPage = 5, quarterTurns = 0)
    }

    @Test
    fun theListButtonsFollowThePagesAndTheSelection() {
        assertButtons(MainListButtons(hasPages = false, hasSelection = false, allSelected = false), groups = 0, selected = 0)
        assertButtons(MainListButtons(hasPages = true, hasSelection = false, allSelected = false), groups = 8, selected = 0)
        assertButtons(MainListButtons(hasPages = true, hasSelection = true, allSelected = false), groups = 8, selected = 2)
        assertButtons(MainListButtons(hasPages = true, hasSelection = true, allSelected = true), groups = 8, selected = 8)
        assertFalse(MainListButtons.of(groups = 8, selected = 0).selectionActions)
        assertTrue(MainListButtons.of(groups = 8, selected = 1).selectionActions)
    }

    @Test
    fun thePositionDialogAcceptsOnlyAnotherPosition() {
        assertAccepted(false, chosen = null, current = 5)
        assertAccepted(false, chosen = 5, current = 5)
        assertAccepted(true, chosen = 9, current = 5)
        assertAccepted(true, chosen = 1, current = null)
        assertDefault(1, fromMainButton = true, chosen = 1, defaultPosition = 5)
        assertDefault(5, fromMainButton = false, chosen = 1, defaultPosition = 5)
        assertDefault(9, fromMainButton = true, chosen = 9, defaultPosition = 3)
        assertDefault(3, fromMainButton = false, chosen = 9, defaultPosition = 3)
    }

    @Test
    fun aDragMovesOneGroupAndKeepsTheOrderOfTheOthers() {
        assertDragOrder(listOf(2, 0, 1, 3, 4, 5, 6, 7), groups = 8, from = 2, to = 0)
        assertDragOrder(listOf(0, 1, 2, 3, 5, 4, 6, 7), groups = 8, from = 4, to = 5)
        assertDragOrder(List(8) { it }, groups = 8, from = 4, to = 4)
        assertDragOrder(listOf(1, 2, 3, 0), groups = 4, from = 0, to = 3)
    }

    @Test
    fun consecutiveMovesOfTheDraggedGroupAreOneMove() {
        for (from in 0 until 6) {
            for (middle in 0 until 6) {
                for (to in 0 until 6) {
                    val stepwise = dragOrder(6, from, middle).toMutableList()
                    stepwise.add(to, stepwise.removeAt(middle))
                    assertDragOrder(stepwise, groups = 6, from = from, to = to)
                }
            }
        }
    }

    @Test
    fun aListMoveGivesTheSameOrderAsTheDrag() {
        for (from in 0 until 7) {
            for (to in 0 until 7) {
                val moved = MutableList(7) { it }
                moved.add(to, moved.removeAt(from))
                assertDragOrder(moved, groups = 7, from = from, to = to)
            }
        }
    }

    @Test
    fun aSelectionKnowsItsGroups() {
        val selection = PageSelection.of(130, listOf(0, 63, 64, 129, 130, -1))
        assertSelection(listOf(0, 63, 64, 129), selection)
        assertTrue(63 in selection)
        assertTrue(64 in selection)
        assertFalse(1 in selection)
        assertFalse(130 in selection)
    }

    @Test
    fun aSelectionGivesACopyOfItsWords() {
        val selection = PageSelection.of(130, listOf(0, 63, 64, 129))
        val words = selection.toLongArray()
        assertWords(listOf(1L or (1L shl 63), 1L, 2L), words)
        words[0] = 0L
        assertSelection(listOf(0, 63, 64, 129), selection)
        assertWords(emptyList(), PageSelection.none(0).toLongArray())
    }

    @Test
    fun aSelectionChangesOneGroupAtATime() {
        val one = PageSelection.none(8).with(1, selected = true)
        assertSelection(listOf(1), one)
        val two = one.with(3, selected = true)
        assertSelection(listOf(1, 3), two)
        assertSelection(listOf(3), two.with(1, selected = false))
        assertUnchanged(two, index = 3, selected = true)
        assertUnchanged(two, index = 8, selected = true)
        assertUnchanged(two, index = 0, selected = false)
        assertSelection(listOf(1), one)
    }

    @Test
    fun aSelectionCanHoldEveryGroupOrNone() {
        assertSelection(List(8) { it }, PageSelection.of(8, 0 until 8))
        assertSelection(emptyList(), PageSelection.none(8))
        assertSelection(emptyList(), PageSelection.of(0, 0 until 8))
        assertSameSelection(PageSelection.of(8, listOf(2, 5)), PageSelection.none(8).with(5, selected = true).with(2, selected = true))
    }

    private fun assertPer(expected: Int, rows: Int, columns: Int) =
        assertEquals(expected, MainPages.perGroup(config(rows, columns)))

    private fun assertGroups(expected: Int, totalPages: Int, per: Int) =
        assertEquals(expected, MainPages.groupCount(totalPages, per))

    private fun assertLabel(expected: String, group: Int, groups: Int) =
        assertEquals(expected, MainPages.label(group, groups))

    private fun assertCellSize(expected: Pair<Float, Float>, group: Int, per: Int, totalPages: Int, sizes: PageSizes) =
        assertEquals(expected, MainPages.cellSize(group, per, totalPages, sizes, FALLBACK.first, FALLBACK.second))

    private fun assertPositions(expected: Set<Int>, groups: List<Int>, per: Int, positions: IntArray) =
        assertEquals(expected, MainPages.positionsOf(groups, per, positions, DEFAULT))

    private fun assertMark(expected: Int, positions: Set<Int>) =
        assertEquals(expected, MainPages.positionMark(positions, DEFAULT))

    private fun assertTargets(expected: List<Int>, selected: List<Int>, groups: Int) =
        assertEquals(expected, MainPages.positionTargets(selected, groups))

    private fun assertCropped(expected: Boolean, group: Int, per: Int, crops: Map<Int, PdfCropRect>) =
        assertEquals(expected, MainPages.isCropped(group, per, crops))

    private fun assertCropper(
        group: Int,
        per: Int,
        rotation: IntArray,
        crops: Map<Int, PdfCropRect>,
        allPages: Boolean,
        firstPage: Int,
        quarterTurns: Int
    ) {
        val start = MainPages.cropperStart(group, per, rotation, crops, allPages)
        assertEquals(firstPage, start.firstPage)
        assertEquals(quarterTurns, start.quarterTurns)
        assertArrayEquals(PdfCrops.toDisplay(crops[firstPage], quarterTurns), start.frame, 0f)
        assertEquals(allPages, start.allPages)
    }

    private fun assertButtons(expected: MainListButtons, groups: Int, selected: Int) =
        assertEquals(expected, MainListButtons.of(groups, selected))

    private fun assertAccepted(expected: Boolean, chosen: Int?, current: Int?) =
        assertEquals(expected, MainPages.positionAccepted(chosen, current))

    private fun assertDefault(expected: Int, fromMainButton: Boolean, chosen: Int, defaultPosition: Int) =
        assertEquals(expected, MainPages.defaultAfterPosition(fromMainButton, chosen, defaultPosition))

    private fun assertDragOrder(expected: List<Int>, groups: Int, from: Int, to: Int) =
        assertEquals(expected, dragOrder(groups, from, to))

    private fun dragOrder(groups: Int, from: Int, to: Int): List<Int> = List(groups) { slot -> MainPages.groupAt(slot, from, to) }

    private fun assertWords(expected: List<Long>, words: LongArray) = assertEquals(expected, words.toList())

    private fun assertSelection(expected: List<Int>, selection: PageSelection) {
        assertEquals(expected, selection.indices)
        assertEquals(expected.size, selection.count)
    }

    private fun assertUnchanged(selection: PageSelection, index: Int, selected: Boolean) =
        assertSame(selection, selection.with(index, selected))

    private fun assertSameSelection(expected: PageSelection, actual: PageSelection) {
        assertEquals(expected, actual)
        assertEquals(expected.hashCode(), actual.hashCode())
    }

    private fun config(rows: Int, columns: Int) = NupConfig(
        rows = rows,
        cols = columns,
        marginMm = 0,
        isLandscape = false,
        drawFrame = false,
        scaleIndividually = false,
        fitIndividually = false
    )

    private companion object {
        const val DEFAULT = 5
        val FALLBACK = 595f to 421f
        val CROP = PdfCropRect(0f, 0f, 1f, 0.5f)
    }
}
