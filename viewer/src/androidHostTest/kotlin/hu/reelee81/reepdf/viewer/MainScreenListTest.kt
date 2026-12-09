package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainListButtons
import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import java.util.BitSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenListTest {
    private val shell = FakeShell()
    private var shown = config(rows = 1, columns = 1)
    private val list: MainScreenList = MainScreenList(shell, { list.dragging }) { shown }

    @Test
    fun aLoadedListGivesLabelsSizesAndNoSelection() {
        list.reloadStarted()
        assertTrue(list.reloading)
        list.loaded(MainListCells(3, floatArrayOf(595f, 842f, 595f), floatArrayOf(842f, 595f, 842f), 100f, 200f))
        assertFalse(list.reloading)
        assertEquals(3, list.count)
        assertLabels(listOf("1/3", "2/3", "3/3"))
        assertSize(1, 842f, 595f)
        assertSelected(emptyList())
    }

    @Test
    fun aListWithoutPageSizesUsesTheFallbackEverywhere() {
        list.loaded(MainListCells(2, null, null, 100f, 200f))
        assertSize(0, 100f, 200f)
        assertSize(1, 100f, 200f)
    }

    @Test
    fun clearingEmptiesTheListAndTheSelection() {
        load(4)
        list.select(1, checked = true)
        list.clear()
        assertEquals(0, list.count)
        assertSelected(emptyList())
        assertButtons(MainListButtons(hasPages = false, hasSelection = false, allSelected = false))
    }

    @Test
    fun theSelectionAfterAReloadDropsWhatIsOutOfRange() {
        load(3)
        assertRestored(listOf(2, 0), setOf(2, 5, 0))
        assertSelected(listOf(0, 2))
        assertTrue(list.isSelected(2))
        assertFalse(list.isSelected(1))
    }

    @Test
    fun selectingFollowsTheButtonsRule() {
        load(3)
        assertButtons(MainListButtons(hasPages = true, hasSelection = false, allSelected = false))
        list.select(1, checked = true)
        assertButtons(MainListButtons(hasPages = true, hasSelection = true, allSelected = false))
        assertChangedBySelectAll(listOf(0, 2), checked = true)
        assertButtons(MainListButtons(hasPages = true, hasSelection = true, allSelected = true))
        assertChangedBySelectAll(listOf(0, 1, 2), checked = false)
        assertSelected(emptyList())
        list.select(2, checked = true)
        list.select(2, checked = false)
        assertSelected(emptyList())
    }

    @Test
    fun aTickedBoxChangesTheSelectionAndShowsTheButtonsEveryTime() {
        load(3)
        val before = shell.buttonWrites
        list.toggle(1)
        assertSelected(listOf(1))
        assertEquals(before + 1, shell.buttonWrites)
        list.toggleAll()
        assertSelected(listOf(0, 1, 2))
        assertEquals(before + 2, shell.buttonWrites)
        list.toggle(0)
        assertSelected(listOf(1, 2))
        list.toggleAll()
        assertSelected(listOf(0, 1, 2))
        list.toggleAll()
        assertSelected(emptyList())
        assertEquals(before + 5, shell.buttonWrites)
    }

    @Test
    fun twoTogglesInARowFlipFromTheCurrentSelection() {
        load(3)
        list.toggle(2)
        list.toggle(2)
        assertSelected(emptyList())
        list.toggleAll()
        list.toggleAll()
        assertSelected(emptyList())
    }

    @Test
    fun removingTheSelectedCellsKeepsTheOtherLabelsUntilTheReload() {
        load(4)
        list.select(1, checked = true)
        list.select(3, checked = true)
        assertRemoved(listOf(3, 1))
        assertEquals(2, list.count)
        assertLabels(listOf("1/4", "3/4"))
        assertSelected(emptyList())
        assertRemoved(emptyList())
    }

    @Test
    fun aDraggedCellShowsItsOwnGroupEverywhere() {
        load(3)
        list.arraysLoaded(PageArrays(intArrayOf(0, 0, 1), intArrayOf(5, 9, 1), mapOf(2 to CROP)))
        list.select(2, checked = true)
        list.dragStarted()
        list.dragMoved(2, 1)
        list.dragMoved(1, 0)
        assertLabels(listOf("3/3", "1/3", "2/3"))
        assertMarks(listOf(1, 5, 9))
        assertCropped(listOf(true, false, false))
        assertTrue(list.isSelected(0))
        assertSelected(listOf(0))
        assertNull(list.cropperStart(0))
        assertTrue(list.dragEnded())
        list.dragFinished()
        assertCropperGroup(slot = 0, firstPage = 2, quarterTurns = 1)
        assertCropperGroup(slot = 1, firstPage = 0, quarterTurns = 0)
    }

    @Test
    fun aCellCarriesEverythingItsGroupShows() {
        list.loaded(MainListCells(2, floatArrayOf(595f, 842f), floatArrayOf(842f, 595f), 100f, 200f))
        list.arraysLoaded(PageArrays(IntArray(2), intArrayOf(5, 9), mapOf(1 to CROP)))
        assertCell(MainListCell(group = 1, label = "2/2", width = 842f, height = 595f, mark = 9, cropped = true), slot = 1)
        list.dragStarted()
        list.dragMoved(1, 0)
        assertCell(MainListCell(group = 1, label = "2/2", width = 842f, height = 595f, mark = 9, cropped = true), slot = 0)
        assertCell(MainListCell(group = 0, label = "1/2", width = 595f, height = 842f, mark = 5, cropped = false), slot = 1)
    }

    @Test
    fun theSavedBitsAreTheOldOneByOneBits() {
        load(200)
        assertSavedBits()
        for (slot in listOf(0, 3, 63, 64, 130, 199)) list.select(slot, checked = true)
        assertSavedBits()
        list.dragStarted()
        list.dragMoved(3, 150)
        list.dragEnded()
        list.dragFinished()
        assertSavedBits()
        list.removeSelected()
        list.select(1, checked = true)
        assertSavedBits()
        list.selectAll(checked = true)
        assertSavedBits()
    }

    @Test
    fun aDragNotYetReorderedSavesTheSelectionInTheOrderOnDisk() {
        load(4)
        list.select(0, checked = true)
        list.dragStarted()
        list.dragMoved(0, 3)
        assertSelected(listOf(3))
        assertSavedSlots(listOf(0))
        assertTrue(list.dragEnded())
        assertSavedSlots(listOf(0))
        list.dragRefused()
        assertSavedSlots(listOf(0))
        list.dragStarted()
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        list.dragFinished()
        assertSavedSlots(listOf(2))
    }

    @Test
    fun aRealReorderIsBusyUntilItStarts() {
        load(3)
        list.select(0, checked = true)
        list.dragStarted()
        assertTrue(list.dragging)
        list.dragMoved(0, 1)
        list.dragMoved(1, 2)
        assertTrue(list.dragEnded())
        assertTrue(list.dragging)
        assertLabels(listOf("2/3", "3/3", "1/3"))
        assertSelected(listOf(2))
        assertReorder(listOf(1, 2, 0))
        assertTrue(list.dragging)
        list.dragFinished()
        assertFalse(list.dragging)
        assertReorder(null)
    }

    @Test
    fun aDragBackToItsPlaceReordersNothing() {
        load(3)
        list.dragStarted()
        list.dragMoved(1, 2)
        list.dragMoved(2, 1)
        assertFalse(list.dragEnded())
        assertFalse(list.dragging)
        assertReorder(null)
        assertLabels(listOf("1/3", "2/3", "3/3"))
    }

    @Test
    fun aDragWithoutAMoveReordersNothing() {
        load(3)
        list.dragStarted()
        assertFalse(list.dragEnded())
        assertFalse(list.dragging)
    }

    @Test
    fun aReloadAfterTheReorderShowsTheGroupsInOrderAgain() {
        load(3)
        list.dragStarted()
        list.dragMoved(0, 2)
        list.dragEnded()
        list.dragFinished()
        load(3)
        assertLabels(listOf("1/3", "2/3", "3/3"))
    }

    @Test
    fun resettingThePositionsMakesANewArrayAndShowsTheButtons() {
        load(2)
        val old = intArrayOf(5, 9)
        list.arraysLoaded(PageArrays(IntArray(2), old, emptyMap()))
        list.resetPositions(3)
        assertEquals(3, list.defaultPosition)
        assertEquals(listOf(3, 3), list.positions.toList())
        assertEquals(listOf(5, 9), old.toList())
        assertEquals(1, shell.buttonWrites)
    }

    @Test
    fun theMainButtonShowsTheSelectionOrEveryGroup() {
        load(2)
        list.arraysLoaded(PageArrays(IntArray(2), intArrayOf(5, 9), emptyMap()))
        assertMainMark(MainPages.MIXED_POSITION)
        list.select(1, checked = true)
        assertMainMark(9)
        list.select(1, checked = false)
        list.arraysLoaded(PageArrays(IntArray(2), intArrayOf(5, 5), emptyMap()))
        assertMainMark(5)
        list.defaultPosition = 7
        list.clear()
        assertMainMark(7)
    }

    @Test
    fun theGroupSizeFollowsTheBuiltLayoutOrTheFields() {
        shown = config(rows = 2, columns = 1)
        assertPer(2)
        list.built = config(rows = 2, columns = 3)
        assertPer(6)
        assertSame(list.built, list.mapping)
        list.workspaceCleared()
        assertNull(list.built)
        assertPer(2)
    }

    @Test
    fun anOperationResultReplacesTheArraysAndTheLayout() {
        load(2)
        val built = config(rows = 1, columns = 2)
        list.applied(PageArrays(intArrayOf(1, 0), intArrayOf(9, 9), mapOf(0 to CROP)), 9, built)
        assertEquals(9, list.defaultPosition)
        assertSame(built, list.built)
        assertEquals(listOf(1, 0), list.rotation.toList())
        assertEquals(mapOf(0 to CROP), list.crops)
        list.arraysCleared()
        assertEquals(0, list.positions.size)
        assertSame(built, list.built)
    }

    @Test
    fun theCurrentPositionIsTheOnlyOneOfTheGroups() {
        load(3)
        list.arraysLoaded(PageArrays(IntArray(3), intArrayOf(5, 5, 9), emptyMap()))
        assertCurrent(5, listOf(0, 1))
        assertCurrent(null, listOf(1, 2))
    }

    @Test
    fun aReloadHeadsForItsTargetOrTheShownSpot() {
        val shown = MainListSpot(3, -12)
        assertHeading(MainListSpot(7, -3, setOf(2)), MainReload(7, -3, restorePrevious = false, selected = setOf(2)), shown)
        assertHeading(MainListSpot(3, -12, setOf(1)), MainReload(null, 40, restorePrevious = true, selected = setOf(1)), shown)
        assertHeading(MainListSpot(null, 0, null), MainReload(null, 40, restorePrevious = false, selected = null), shown)
        assertHeading(MainListSpot(null, 0, null), MainReload(null, 40, restorePrevious = true, selected = null), MainListSpot(null, 0))
    }

    @Test
    fun theRecordCarriesTheHeadingUntilTheListReachesIt() {
        load(4)
        list.select(1, checked = true)
        val live = MainScreenSaved.Spot(2, -5, 30)
        val heading = list.headTo(MainReload(7, -3, restorePrevious = false, selected = setOf(0, 70)), MainListSpot(2, -5))
        list.clear()
        assertSpot(MainScreenSaved.Spot(7, -3, 30), live)
        assertSavedSelection(setOf(0, 70))
        list.reached(MainListSpot(7, -3, setOf(0, 70)))
        assertSpot(MainScreenSaved.Spot(7, -3, 30), live)
        list.reached(heading)
        assertSpot(live, live)
        assertSavedSelection(emptySet())
    }

    @Test
    fun aHeadingToTheTopRecordsNoSpotAndNoSelection() {
        list.headTo(MainReload(null, 0, restorePrevious = false, selected = null), MainListSpot(2, -5))
        assertSpot(MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, 30), MainScreenSaved.Spot(2, -5, 30))
        assertSpot(MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, MainScreenSaved.NO_POSITION), null)
        assertSavedSelection(emptySet())
    }

    @Test
    fun onlyTheNewestHeadingCountsAndAClearedWorkspaceDropsIt() {
        val first = list.headTo(MainReload(7, -3, restorePrevious = false, selected = setOf(1)), MainListSpot(null, 0))
        val newest = list.headTo(MainReload(9, -1, restorePrevious = false, selected = setOf(2)), MainListSpot(null, 0))
        list.reached(first)
        assertSpot(MainScreenSaved.Spot(9, -1, 0), MainScreenSaved.Spot(0, 0, 0))
        assertSavedSelection(setOf(2))
        list.arraysCleared()
        assertSpot(MainScreenSaved.Spot(0, 0, 0), MainScreenSaved.Spot(0, 0, 0))
        list.headTo(newest)
        list.workspaceCleared()
        assertSavedSelection(emptySet())
        assertSpot(null, null)
    }

    @Test
    fun theMainScreenIsHeldWhileADragWaitsForItsReorder() {
        val calls = mutableListOf<String>()
        val runner = FakeRunner(calls)
        val state = MainScreenState(
            CoroutineScope(Dispatchers.Unconfined),
            FakeSettings(),
            FakeProfiles(),
            shell,
            runner,
            FakeWork(runner, calls),
            FakeStartup(calls),
            MainOperationBackup(),
            FakeDialogShell(calls),
            FakeSignatureShell(calls),
            FakeListShell(calls),
            FakeRenderer(calls),
            "3.35"
        )
        assertFalse(state.isHeld)
        state.list.dragStarted()
        assertTrue(state.isHeld)
        state.list.dragEnded()
        assertFalse(state.isHeld)
    }

    private fun load(groups: Int) = list.loaded(MainListCells(groups, null, null, 595f, 842f))

    private fun assertLabels(expected: List<String>) = assertEquals(expected, List(list.count) { list.cell(it).label })

    private fun assertSize(slot: Int, width: Float, height: Float) {
        assertEquals(width, list.cell(slot).width, 0f)
        assertEquals(height, list.cell(slot).height, 0f)
    }

    private fun assertSelected(expected: List<Int>) {
        assertEquals(expected, list.selectedSlots())
        assertEquals(expected.size, list.selectedCount)
    }

    private fun assertRestored(expected: List<Int>, indices: Set<Int>) = assertEquals(expected, list.restoreSelection(indices))

    private fun assertChangedBySelectAll(expected: List<Int>, checked: Boolean) = assertEquals(expected, list.selectAll(checked))

    private fun assertRemoved(expected: List<Int>) = assertEquals(expected, list.removeSelected())

    private fun assertButtons(expected: MainListButtons) = assertEquals(expected, list.buttons)

    private fun assertCell(expected: MainListCell, slot: Int) = assertEquals(expected, list.cell(slot))

    private fun assertSavedBits() = assertSavedSlots(list.selectedSlots())

    private fun assertSavedSlots(expected: List<Int>) {
        val oneByOne = BitSet()
        for (slot in expected) oneByOne.set(slot)
        assertArrayEquals(oneByOne.toByteArray(), BitSet.valueOf(list.savedSelection()).toByteArray())
    }

    private fun assertHeading(expected: MainListSpot, reload: MainReload, shown: MainListSpot) {
        val heading = list.headTo(reload, shown)
        assertEquals(listOf(expected.first, expected.offset, expected.selected), listOf(heading.first, heading.offset, heading.selected))
    }

    private fun assertSpot(expected: MainScreenSaved.Spot?, live: MainScreenSaved.Spot?) {
        val spot = list.savedSpot(live)
        assertEquals(expected?.let { listOf(it.first, it.offset, it.rootScroll) }, spot?.let { listOf(it.first, it.offset, it.rootScroll) })
    }

    private fun assertSavedSelection(expected: Set<Int>) {
        val bits = BitSet.valueOf(list.savedSelection())
        assertEquals(expected, bits.stream().toArray().toSet())
    }

    private fun assertMarks(expected: List<Int>) = assertEquals(expected, List(list.count) { list.cell(it).mark })

    private fun assertCropped(expected: List<Boolean>) = assertEquals(expected, List(list.count) { list.cell(it).cropped })

    private fun assertCropperGroup(slot: Int, firstPage: Int, quarterTurns: Int) {
        val start = requireNotNull(list.cropperStart(slot))
        assertEquals(firstPage, start.firstPage)
        assertEquals(quarterTurns, start.quarterTurns)
    }

    private fun assertReorder(expected: List<Int>?) = assertEquals(expected, list.takeReorder())

    private fun assertMainMark(expected: Int) = assertEquals(expected, list.mainMark)

    private fun assertPer(expected: Int) = assertEquals(expected, list.per)

    private fun assertCurrent(expected: Int?, slots: List<Int>) = assertEquals(expected, list.currentPosition(slots))

    private fun config(rows: Int, columns: Int) = NupConfig(
        rows = rows,
        cols = columns,
        marginMm = 0,
        isLandscape = false,
        drawFrame = false,
        scaleIndividually = false,
        fitIndividually = false
    )

    private class FakeShell : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override val hasWorkFile = true
        var buttonWrites = 0

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun dropFocus(field: MainField) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit

        override fun showButtons() {
            buttonWrites++
        }
    }

    private class FakeSettings : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = throw UnsupportedOperationException()
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }

    private companion object {
        val CROP = PdfCropRect(0f, 0f, 1f, 0.5f)
    }
}
