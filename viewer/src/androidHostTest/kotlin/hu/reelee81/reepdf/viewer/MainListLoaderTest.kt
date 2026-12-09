package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainListLoaderTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val startupShell = FakeStartup(calls)
    private val listShell = FakeListShell(calls)
    private val renderer = FakeRenderer(calls)
    private val backup = MainOperationBackup()
    private val state = MainScreenState(
        scope, FakeSettings(), FakeProfiles(), FakeShell(calls), runner, work, startupShell, backup, FakeDialogShell(calls),
        FakeSignatureShell(calls), listShell, renderer, "3.35"
    )
    private val operations = state.operations
    private val list = state.list
    private val thumbnails = state.thumbnails

    init {
        state.started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aReloadEmptiesTheListAndReadsTheCellsOfTheBuiltLayoutInTheBackground() {
        list.built = BUILT
        val reload = MainReload(null, 0, restorePrevious = false, selected = null, thumbnailsFrom = 0)
        operations.reload(reload) { calls += "started" }
        assertCalls("list removedAll 4", "reload")
        assertEquals(0, list.count)
        assertTrue(list.reloading)
        assertSame(reload, work.reloads.single())
        assertEquals(4 to BUILT, work.reads.single())
        assertFalse(operations.busy().takesIncoming)
        work.releaseReload()
        assertTrue(operations.busy().takesIncoming)
        assertFalse(list.reloading)
        assertCalls("list removedAll 4", "reload", "showButtons", "started")
    }

    @Test
    fun anEmptyListIsReleasedAtOnceInItsOrder() {
        work.holdsUnlock = true
        backup.saveSelection(listOf(1), 2, -5)
        reload()
        calls.clear()
        work.releaseReload()
        assertCalls("showButtons", "endUnlockHold", "unlockIfAsked", "started")
        assertEquals(emptySet<Int>(), backup.read(defaultPosition = 0).selected)
        listShell.runLater()
        assertCalls("showButtons", "endUnlockHold", "unlockIfAsked", "started", "dropCancelCopies", "maybeRecreate")
    }

    @Test
    fun aListLaidOutDuringTheWatchdogRedrawLeavesNoTimerBehind() {
        reload()
        work.releaseReload(cells(2))
        listShell.runLater()
        listShell.frame()
        assertTrue(listShell.watching)
        for (slot in 0..1) renderer.draw(thumbnails.key(slot))
        listShell.shown = 0..1
        calls.clear()
        listShell.advance(500)
        assertTrue("started" in calls)
        assertFalse(listShell.watching)
        assertEquals(0, listShell.waiting)
    }

    @Test
    fun anOperationStartedByTheReleaseKeepsItsCancelItsSelectionAndItsLock() {
        work.holdsUnlock = true
        listShell.spot = MainListSpot(1, -9)
        operations.reload(MainReload(null, 0, restorePrevious = false, selected = setOf(2), thumbnailsFrom = 0)) { operations.rotate(0) }
        work.releaseReload(cells(4))
        listShell.runLater()
        for (slot in 0..3) renderer.draw(thumbnails.key(slot))
        listShell.shown = 0..1
        calls.clear()
        listShell.frame()
        assertEquals(listOf(2), work.started.single().selected)
        assertEquals(true, operations.operationWindow?.cancelEnabled)
        val saved = backup.read(defaultPosition = 0)
        assertEquals(setOf(2), saved.selected)
        assertEquals(listOf(1, -9), listOf(saved.first, saved.offset))
        val launched = calls.indexOf("launch ROTATION")
        assertTrue(calls.indexOf("unlockIfAsked") in 0 until launched)
        assertFalse(calls.drop(launched).any { it == "unlock" || it == "unlockIfAsked" })
        listShell.runLater()
        assertFalse("dropCancelCopies" in calls)
    }

    @Test
    fun theReleaseDisablesTheCancelBeforeTheWindowHidesAndDropsTheCopiesAfterIt() {
        operations.rotate(0)
        val window = requireNotNull(operations.operationWindow)
        runner.finish(FakeResult(MainApplied(list.arrays, 5, state.fields.layout(), emptyList(), cleared = false, pageSizes = null)))
        operations.onState(runner.state.value)
        assertTrue(window.cancelEnabled)
        calls.clear()
        work.releaseReload()
        assertFalse(window.cancelEnabled)
        assertFalse(operations.operationShown)
        assertFalse("dropCancelCopies" in calls)
        listShell.runLater()
        assertEquals(listOf("dropCancelCopies", "maybeRecreate"), calls.takeLast(2))
    }

    @Test
    fun aReleaseLeavesTheCancelAndTheBackupOfAnOperationStartedWhileItWaited() {
        reloadAndWait()
        list.select(1, true)
        operations.rotate(0)
        releaseWaiting()
        assertTrue(requireNotNull(operations.operationWindow).cancelEnabled)
        assertEquals(setOf(1), backup.read(0).selected)
    }

    @Test
    fun aReleaseDuringTheCancelOfAnOperationStartedWhileItWaitedKeepsTheCancelCopies() {
        reloadAndWait()
        operations.rotate(0)
        operations.cancelPressed()
        assertFalse(operations.operationShown)
        releaseWaiting()
        assertFalse("dropCancelCopies" in calls)
    }

    @Test
    fun aReleaseQueuedBeforeTheScreenEndedDoesNothing() {
        operations.rotate(0)
        reload()
        work.releaseReload(cells(6))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        for (slot in 0..5) arrive(slot)
        startupShell.ending = true
        calls.clear()
        listShell.runLater()
        assertFalse("started" in calls)
        assertFalse("dropCancelCopies" in calls)
        assertTrue(requireNotNull(operations.operationWindow).cancelEnabled)
    }

    @Test
    fun aReleaseDuringADragDropsTheEarlierCopiesAndTheReorderStillSavesTheSelectionOfItsLift() {
        reloadAndWait()
        list.select(3, true)
        listShell.spot = MainListSpot(1, -4)
        operations.dragStarted()
        releaseWaiting()
        assertTrue("dropCancelCopies" in calls)
        list.select(3, false)
        listShell.spot = MainListSpot(0, 0)
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertEquals(PdfOperationKind.REORDER, work.started.single().kind)
        val saved = backup.read(0)
        assertEquals(setOf(3), saved.selected)
        assertEquals(listOf(1, -4), listOf(saved.first, saved.offset))
    }

    @Test
    fun aDragThatMovedNothingLetsTheReleaseClearTheBackupAndDropTheCopies() {
        reloadAndWait()
        list.select(3, true)
        operations.dragStarted()
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        releaseWaiting()
        assertEquals(emptySet<Int>(), backup.read(0).selected)
        assertTrue("dropCancelCopies" in calls)
    }

    @Test
    fun aReleaseLeavesTheCancelAndTheBackupOfAReorderStartedWhileItWaited() {
        reloadAndWait()
        list.select(1, true)
        operations.dragStarted()
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        releaseWaiting()
        assertTrue(requireNotNull(operations.operationWindow).cancelEnabled)
        assertEquals(setOf(1), backup.read(0).selected)
        assertFalse("dropCancelCopies" in calls)
    }

    @Test
    fun theCancelCopiesStayWhileACancelRestores() {
        reload()
        work.releaseReload()
        operations.rotate(0)
        operations.cancelPressed()
        runner.cancelled()
        operations.onState(runner.state.value)
        assertTrue(operations.updateShown)
        calls.clear()
        listShell.runLater()
        assertCalls("maybeRecreate")
    }

    @Test
    fun anEndingScreenDropsTheCopiesButSkipsTheDeferredRecreation() {
        reload()
        work.releaseReload()
        startupShell.ending = true
        calls.clear()
        listShell.runLater()
        assertCalls("dropCancelCopies")
    }

    @Test
    fun aDroppedReloadShowsNothingAndStartsNothing() {
        reload("first")
        reload("second")
        calls.clear()
        work.releaseReload(cells(4))
        assertEquals(0, list.count)
        assertCalls()
        work.releaseReload()
        assertCalls("showButtons", "second")
        reload("third")
        state.loader.drop()
        calls.clear()
        work.releaseReload(cells(4))
        assertCalls()
        assertTrue(list.reloading)
    }

    @Test
    fun theListGoesToTheHeadingAndRestoresTheSelectionBeforeItWaits() {
        operations.reload(MainReload(6, -20, restorePrevious = false, selected = setOf(1, 5, 9))) { calls += "started" }
        calls.clear()
        work.releaseReload(cells(8))
        assertCalls("list inserted 8", "showButtons")
        listShell.runLater()
        assertCalls("list inserted 8", "showButtons", "list scrollTo 6 -20", "list changed 1..5", "showButtons")
        assertEquals(listOf(1, 5), list.selectedSlots())
        val live = MainScreenSaved.Spot(2, -3, 0)
        assertSame(live, list.savedSpot(live))
        assertTrue(listShell.watching)
    }

    @Test
    fun aKeptSpotIsTheHeadingWhenTheReloadHasNone() {
        listShell.spot = MainListSpot(3, -12)
        operations.reload(MainReload(null, 0, restorePrevious = true, selected = null), null)
        work.releaseReload(cells(8))
        calls.clear()
        listShell.runLater()
        assertCalls("list scrollTo 3 -12")
    }

    @Test
    fun aHeadingBeyondTheShorterListIsDroppedAndTheListStaysAtItsStart() {
        listShell.spot = MainListSpot(8, -12)
        operations.reload(MainReload(null, 0, restorePrevious = true, selected = null), null)
        assertTrue("list removedAll 4" in calls)
        work.releaseReload(cells(8))
        calls.clear()
        listShell.runLater()
        assertCalls()
        listShell.spot = MainListSpot(6, -12)
        operations.reload(MainReload(null, 0, restorePrevious = true, selected = null), null)
        work.releaseReload(cells(7))
        calls.clear()
        listShell.runLater()
        assertCalls("list scrollTo 6 -12")
    }

    @Test
    fun theReleaseWaitsForTheFirstLayoutAndTheShownThumbnailsAround() {
        operations.showUpdate(null)
        reload(from = 90)
        work.releaseReload(cells(12))
        listShell.runLater()
        calls.clear()
        listShell.frame()
        assertTrue(listShell.watching)
        assertCalls()

        listShell.shown = 2..5
        listShell.frame()
        assertFalse(listShell.watching)
        assertEquals("list changed 2..5", calls[0])
        assertEquals("render retainOnly ${keys(0..11).sorted()}", calls[1])
        assertEquals("render focus ${keys(0..9)}", calls[2])
        assertEquals(10, calls.count { it.startsWith("render request") })
        assertEquals(90, percent())

        for (slot in 0..4) arrive(slot)
        assertEquals(95, percent())
        for (slot in 5..9) arrive(slot)
        assertFalse("started" in calls)
        listShell.runLater()
        assertTrue("started" in calls)
        assertEquals(40, percent(tracker = 40))
    }

    @Test
    fun cachedThumbnailsReleaseAtTheFirstLayout() {
        reload()
        work.releaseReload(cells(6))
        listShell.runLater()
        for (slot in 0..5) renderer.draw(thumbnails.key(slot))
        listShell.shown = 0..1
        listShell.frame()
        assertTrue("started" in calls)
        assertFalse(calls.any { it.startsWith("render request") })
    }

    @Test
    fun theWatchdogRedrawsUntilTheFirstLayoutAndGivesUpAfterFifteenSeconds() {
        reload()
        work.releaseReload(cells(8))
        listShell.runLater()
        calls.clear()
        listShell.advance(14_999)
        assertEquals(29, calls.count { it == "list redraw" })
        assertFalse("started" in calls)
        listShell.advance(1)
        assertEquals(30, calls.count { it == "list redraw" })
        assertTrue("started" in calls)
        assertFalse(listShell.watching)
    }

    @Test
    fun theWatchdogAsksAgainAndGivesUpFifteenSecondsAfterTheLastProgress() {
        reload()
        work.releaseReload(cells(12))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        calls.clear()
        renderer.draw(thumbnails.key(0))
        renderer.pending -= thumbnails.key(3)
        listShell.advance(500)
        assertCalls("render retainOnly ${keys(0..11).sorted()}", "render focus ${keys(0..5)}", "render request init|3 3")
        listShell.advance(14_999)
        assertFalse("started" in calls)
        listShell.advance(1)
        assertTrue("started" in calls)
    }

    @Test
    fun theTenMinuteLimitReleasesAWaitThatKeepsMoving() {
        reload()
        work.releaseReload(cells(48))
        listShell.runLater()
        listShell.shown = 0..39
        listShell.frame()
        for (slot in 0 until 41) {
            listShell.advance(14_500)
            arrive(slot)
        }
        listShell.advance(5_499)
        assertFalse("started" in calls)
        listShell.advance(1)
        assertTrue("started" in calls)
    }

    @Test
    fun aReloadOfAStoppedScreenReleasesWithoutWaitingForTheThumbnails() {
        state.stopped()
        reload()
        work.releaseReload(cells(6))
        assertFalse("started" in calls)
        listShell.runLater()
        assertTrue("started" in calls)
        assertFalse(listShell.watching)
        assertFalse(calls.any { it.startsWith("render request") })
    }

    @Test
    fun aHandedOverReloadOfAScreenStoppedBeforeItsFirstLayoutReleasesAtOnce() {
        handedOver()
        state.stopped()
        work.releaseReload(cells(6))
        listShell.runLater()
        assertFalse(operations.handedOver)
        assertTrue("acknowledge 1" in calls)
        assertFalse(listShell.watching)
        assertEquals(0, listShell.waiting)
        assertFalse(calls.any { it.startsWith("render request") })
    }

    @Test
    fun aHandedOverReloadWhoseScreenStopsBeforeItsFirstLayoutReleasesAtTheNextCheck() {
        handedOver()
        work.releaseReload(cells(6))
        listShell.runLater()
        state.stopped()
        listShell.advance(499)
        assertTrue(operations.handedOver)
        listShell.advance(1)
        assertFalse(operations.handedOver)
    }

    @Test
    fun aHandedOverReloadStoppedAfterItsFirstLayoutStillWaitsForTheThumbnails() {
        handedOver()
        work.releaseReload(cells(6))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        state.stopped()
        listShell.advance(500)
        assertTrue(operations.handedOver)
        for (slot in 0..5) arrive(slot)
        listShell.runLater()
        assertFalse(operations.handedOver)
    }

    @Test
    fun aScreenStoppedWhileTheReloadWaitsReleasesAtTheNextCheck() {
        reload()
        work.releaseReload(cells(12))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        state.stopped()
        listShell.advance(499)
        assertFalse("started" in calls)
        listShell.advance(1)
        assertTrue("started" in calls)
    }

    @Test
    fun aThumbnailThatFailedBeforeTheWaitBeganDoesNotHoldTheRelease() {
        reload()
        work.releaseReload(cells(6))
        listShell.runLater()
        renderer.failed += thumbnails.key(5)
        listShell.shown = 0..1
        listShell.frame()
        assertFalse(calls.any { it == "render request ${thumbnails.key(5)} 5" })
        for (slot in 0..4) arrive(slot)
        listShell.runLater()
        assertTrue("started" in calls)
    }

    @Test
    fun anEndingScreenStopsWaitingWithoutARelease() {
        reload()
        work.releaseReload(cells(8))
        listShell.runLater()
        startupShell.ending = true
        calls.clear()
        listShell.advance(700_000)
        assertCalls()
    }

    @Test
    fun aDestroyedScreenStopsTheWaitingReloadWithAllItsTimers() {
        reload()
        work.releaseReload(cells(6))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        assertTrue(listShell.waiting > 0)
        state.destroyed(finishing = false, newest = true)
        assertEquals(0, listShell.waiting)
        assertFalse(listShell.watching)
        for (slot in 0..5) arrive(slot)
        listShell.advance(700_000)
        assertFalse("started" in calls)
    }

    @Test
    fun aDestroyedScreenStartsNoWaitForAListShownAfterIt() {
        reload()
        work.releaseReload(cells(6))
        state.destroyed(finishing = false, newest = true)
        calls.clear()
        listShell.runLater()
        assertEquals(0, listShell.waiting)
        assertFalse(listShell.watching)
        assertCalls()
    }

    @Test
    fun aDroppedReloadStopsWaitingAtItsNextCheck() {
        reload()
        work.releaseReload(cells(12))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        state.loader.drop()
        for (slot in 0..5) arrive(slot)
        listShell.advance(700_000)
        assertFalse("started" in calls)
        assertEquals(0, listShell.waiting)
    }

    private fun reload(name: String = "started", from: Int? = 0) {
        operations.reload(MainReload(null, 0, restorePrevious = false, selected = null, thumbnailsFrom = from)) { calls += name }
    }

    private fun handedOver() {
        list.applied(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()), 5, state.fields.layout())
        operations.rotate(0)
        runner.finish(FakeResult(MainApplied(list.arrays, 5, state.fields.layout(), emptyList(), cleared = false, pageSizes = null)))
        operations.onState(runner.state.value)
        assertTrue(operations.handedOver)
    }

    private fun reloadAndWait() {
        operations.reload(MainReload(null, 0, restorePrevious = false, selected = null), null)
        work.releaseReload(cells(6))
        listShell.runLater()
        listShell.shown = 0..1
        listShell.frame()
        assertFalse(listShell.watching)
    }

    private fun releaseWaiting() {
        calls.clear()
        for (slot in 0..5) arrive(slot)
        listShell.runLater()
        assertTrue("maybeRecreate" in calls)
    }

    private fun arrive(slot: Int) {
        val key = thumbnails.key(slot)
        thumbnails.finished(key, renderer.draw(key))
    }

    private fun percent(tracker: Int? = null): Int = (operations.tick(10_000, 0) { tracker } as MainTick.Draw).percent

    private fun cells(groups: Int) = MainListCells(groups, null, null, 595f, 842f)

    private fun keys(slots: IntRange): List<String> = slots.map { "init|$it" }

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls)

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override val hasWorkFile = true

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun dropFocus(field: MainField) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit

        override fun showButtons() {
            calls += "showButtons"
        }
    }

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, EditorTransfer.Value>()

        override fun text(key: String): String? = (values[key] as? EditorTransfer.Value.Text)?.text

        override fun number(key: String): Int? = (values[key] as? EditorTransfer.Value.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? EditorTransfer.Value.Flag)?.flag

        override fun write(values: Map<String, EditorTransfer.Value>) {
            this.values.putAll(values)
        }
    }

    private class FakeSettings : MainScreenSettings {
        private val store = FakeStore()

        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }

    private companion object {
        val BUILT = NupConfig(
            rows = 2,
            cols = 2,
            marginMm = 0,
            isLandscape = false,
            drawFrame = false,
            scaleIndividually = false,
            fitIndividually = false
        )
    }
}
