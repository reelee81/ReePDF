package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainCropResult
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainPlacerResult
import hu.reelee81.reepdf.core.MainSavedFields
import hu.reelee81.reepdf.core.MainSavedOperation
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PageSelection
import hu.reelee81.reepdf.core.PagesShown
import hu.reelee81.reepdf.core.PdfCrops
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenStartupTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val startupShell = FakeStartup(calls)
    private val signatureShell = FakeSignatureShell(calls)
    private val shell = FakeShell(calls)
    private val store = FakeStore()
    private val backup = MainOperationBackup()
    private val listShell = FakeListShell(calls)
    private val renderer = FakeRenderer(calls)
    private val state = MainScreenState(
        scope, FakeSettings(store), FakeProfiles(), shell, runner, work, startupShell, backup, FakeDialogShell(calls), signatureShell,
        FakeOwnShell(calls), listShell, renderer, "3.35"
    )
    private val startup = state.startup
    private val operations = state.operations
    private val list = state.list
    private val fields = state.fields

    init {
        fields.loadCurrent()
        calls.clear()
        store.writes = 0
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aFreshStartReloadsAtOnceAndObservesWithoutReadingArrays() {
        startup.restore(null)
        settle()
        assertCalls("reload", "observe")
        assertReload(work.reloads.single(), first = null, offset = 0, restorePrevious = true, selected = null, thumbnailsFrom = 0)
        assertFalse(operations.blocked)
        work.releaseReload()
        settle()
        assertCalls("reload", "observe")
        assertTrue(startup.done)
    }

    @Test
    fun aFreshStartLeavesTheWindowOfAnOperationStartedDuringItsReload() {
        startup.restore(null)
        settle()
        assertTrue(operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING, work::launch))
        settle()
        assertTrue(operations.blocked)
        val started = calls.size
        work.releaseReload()
        settle()
        assertTrue(startup.done)
        assertTrue(operations.blocked)
        assertNotNull(operations.operationWindow)
        assertFalse(calls.drop(started).any { it == "hideNotification" })
    }

    @Test
    fun theSavedStateNamesTheOperationThatHasNotBeenTakenOver() {
        assertSavedOperation(null)
        list.defaultPosition = 4
        assertEquals(4, startup.saved(null).defaultPosition)
        runner.start(PdfOperationKind.LAYOUT, "Layout")
        assertSavedOperation(listOf(1L, true, false, null))
        runner.cancel(1)
        assertSavedOperation(listOf(1L, true, true, null))
        runner.cancelled()
        assertSavedOperation(listOf(1L, true, true, null))
        runner.acknowledge(1)
        assertSavedOperation(null)

        assertTrue(operations.rebuild(6, MainStarter.FIELDS))
        assertSavedOperation(listOf(2L, true, false, 6))
        runner.finish(null)
        runner.acknowledge(2)
        runner.start(PdfOperationKind.SIGN, "Signing")
        assertSavedOperation(listOf(3L, false, false, null))
    }

    @Test
    fun theDefaultPositionComesBackAsItWasLeftNotAsItWasLastStored() {
        list.defaultPosition = 4
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        assertEquals(4, list.defaultPosition)
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, defaultPosition = 2))
        assertEquals(2, list.defaultPosition)
    }

    @Test
    fun aRecreatedScreenKeepsThePositionOfTheProfileItsRunningOperationBuilds() {
        runner.start(PdfOperationKind.LAYOUT, "Layout")
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = MainSavedOperation(1, rebuilds = true, cancelled = false, position = 8)))
        assertSavedOperation(listOf(1L, true, false, 8))
    }

    @Test
    fun aDeathAfterAnOperationIsSettledByThePagesOnTheDisk() {
        val operation = MainSavedOperation(77, rebuilds = true, cancelled = false, position = 3)
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = operation))
        settle()
        assertTrue(operations.blocked)
        assertEquals(emptyList<MainReload>(), work.reloads)
        val again = startup.saved(null)
        assertSame(operation, again.operation)
        assertRecord(MainScreenSaved.Spot(0, 0, 0), first = 12, offset = -240, selected = setOf(1, 3))

        val built = BUILT.copy(rows = 7)
        startupShell.arraysArrive(ARRAYS, PagesShown(77, setOf(5), built, 9))
        settle()
        assertReload(work.reloads.single(), first = 12, offset = -240, restorePrevious = false, selected = setOf(5), thumbnailsFrom = 0)
        assertEquals(listOf(built, 9), listOf(list.built, list.defaultPosition))
        work.releaseReload()
        settle()
        assertTrue(startup.done)
        assertFalse(operations.rebuilding)
        assertSavedOperation(null)
    }

    @Test
    fun anInterruptedLayoutStartsAgainWithItsPositionAndUntilThenItIsSavedAgain() {
        val operation = MainSavedOperation(77, rebuilds = true, cancelled = false, position = 3)
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = operation))
        startupShell.arraysArrive(ARRAYS, PagesShown(76, setOf(5), BUILT.copy(rows = 7), 9))
        settle()
        assertReload(work.reloads.single(), first = 12, offset = -240, restorePrevious = false, selected = setOf(1, 3), thumbnailsFrom = 0)
        assertEquals(BUILT, list.built)
        assertSame(operation, startup.saved(null).operation)
        assertFalse(operations.rebuilding)
        work.releaseReload()
        settle()
        assertTrue(operations.rebuilding)
        assertSavedOperation(listOf(1L, true, false, 3))
    }

    @Test
    fun anInterruptedEditIsAppliedAgainAndIsSavedUntilThen() {
        val operation = MainSavedOperation(77, rebuilds = false, cancelled = false, edited = EDITED)
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = operation))
        settle()
        assertEquals(listOf(operation, null), startup.saved(null).let { listOf(it.operation, it.viewerResult) })
        startupShell.arraysArrive(ARRAYS, PagesShown(76, setOf(5), BUILT, 9))
        settle()
        assertReload(work.reloads.single(), first = 12, offset = -240, restorePrevious = false, selected = setOf(1, 3), thumbnailsFrom = 0)
        assertEquals(listOf(null, EDITED), startup.saved(null).let { listOf(it.operation, it.viewerResult) })
        assertFalse("viewer $EDITED" in calls)
        work.releaseReload()
        settle()
        assertEquals(1, calls.count { it == "viewer $EDITED" })
        assertNull(startup.saved(null).viewerResult)
    }

    @Test
    fun aRecreatedScreenTellsWhenThePagesItShowedAreGone() {
        for ((nup, parts) in listOf(true to true, true to false, false to true, false to false)) for (hadPages in listOf(true, false)) {
            calls.clear()
            shell.hasWorkFile = nup
            work.hasSourceParts = parts
            startup.restore(record(placer = null, crop = null, viewer = null, fields = null, first = if (hadPages) 12 else MainScreenSaved.NO_POSITION))
            startupShell.arraysArrive(null)
            settle()
            work.releaseReload()
            settle()
            assertEquals("$nup $parts $hadPages", hadPages && !(nup && parts), "tell WorkspaceCleared" in calls)
            assertEquals("$nup $parts $hadPages", hadPages && !(nup && parts), "clearWorkspace" in calls)
            assertFalse(operations.blocked)
        }
    }

    @Test
    fun whatWaitedForThePagesThatAreGoneIsDroppedWithThem() {
        val interrupted = MainSavedOperation(77, rebuilds = false, cancelled = false, edited = EDITED)
        val waiting = mapOf(
            "placed signature" to record(placer = SIGNED, crop = null, viewer = null, fields = null),
            "open chooser" to record(placer = MainPlacerResult.cancelled(SIGNATURE), crop = null, viewer = null, fields = null),
            "saved edit" to record(placer = null, crop = null, viewer = EDITED, fields = null),
            "interrupted edit" to record(placer = null, crop = null, viewer = null, fields = null, operation = interrupted)
        )
        shell.hasWorkFile = false
        work.hasSourceParts = false
        for ((name, saved) in waiting) {
            calls.clear()
            startup.restore(saved)
            startupShell.arraysArrive(null)
            settle()
            work.releaseReload()
            settle()
            assertEquals(name, listOf("tell WorkspaceCleared"), calls.filter { it.startsWith("tell ") })
            assertResults()
            assertFalse(name, startup.hasResults)
        }
    }

    @Test
    fun aFinishedEditIsNotAppliedAgain() = assertNotAppliedAgain(MainSavedOperation(77, rebuilds = false, cancelled = false, edited = EDITED), writer = 77)

    @Test
    fun aCancelledEditIsNotAppliedAgain() = assertNotAppliedAgain(MainSavedOperation(77, rebuilds = false, cancelled = true, edited = EDITED), writer = 76)

    private fun assertNotAppliedAgain(operation: MainSavedOperation, writer: Long) {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = operation))
        startupShell.arraysArrive(ARRAYS, PagesShown(writer, emptySet(), BUILT, 9))
        settle()
        work.releaseReload()
        settle()
        assertTrue(startup.done)
        assertFalse(calls.any { it.startsWith("viewer ") })
        assertNull(startup.saved(null).viewerResult)
    }

    @Test
    fun theSavedStateHoldsTheEditOfARunningEditOnly() {
        assertTrue(operations.applyEdits(EDITED) { runner.start(it.kind, it.message) })
        assertEquals(EDITED, startup.saved(null).operation?.edited)
        runner.finish(null)
        runner.acknowledge(1)
        runner.start(PdfOperationKind.SIGN, "Signing")
        assertNull(startup.saved(null).operation?.edited)
    }

    @Test
    fun aRecreatedScreenKeepsTheEditItsRunningOperationApplies() {
        runner.start(PdfOperationKind.VIEWER_EDIT, "Layout")
        val operation = MainSavedOperation(1, rebuilds = false, cancelled = false, edited = EDITED)
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, operation = operation))
        assertEquals(EDITED, startup.saved(null).operation?.edited)
    }

    private fun assertSavedOperation(expected: List<Any?>?) =
        assertEquals(expected, startup.saved(null).operation?.let { listOf(it.id, it.rebuilds, it.cancelled, it.position) })

    @Test
    fun aRecreatedScreenRestoresBehindTheUpdateWindowAndObservesOnlyAfterTheArrays() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        settle()
        assertCalls("notify Updating -2", "resetProgress", "reload", "scrollRoot 291", "readSavedPages")
        assertReload(work.reloads.single(), first = 12, offset = -240, restorePrevious = false, selected = setOf(1, 3), thumbnailsFrom = 0)
        assertEquals(BUILT, list.built)
        assertTrue(operations.blocked)
        work.releaseReload()
        settle()
        assertFalse(startup.done)
        assertTrue(operations.blocked)
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertSame(ARRAYS, list.arrays)
        assertEquals(listOf("observe", "hideNotification"), calls.takeLast(2))
        assertFalse(operations.blocked)
        assertTrue(startup.done)
    }

    @Test
    fun theCellsWaitForTheSavedArrays() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        var positionsWhenShown: List<Int>? = null
        var shown: Boolean? = null
        scope.launch {
            shown = list.loadedWithArrays(MainListCells(2, null, null, 595f, 842f)) {
                positionsWhenShown = list.positions.toList()
                true
            }
        }
        settle()
        assertNull(shown)
        assertEquals(0, list.count)
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertEquals(true, shown)
        assertEquals(2, list.count)
        assertEquals(listOf(9, 3), positionsWhenShown)
    }

    @Test
    fun aStaleReloadShowsNoCells() {
        var shown: Boolean? = null
        scope.launch { shown = list.loadedWithArrays(MainListCells(2, null, null, 595f, 842f)) { false } }
        settle()
        assertEquals(false, shown)
        assertEquals(0, list.count)
    }

    @Test
    fun aSavedArrayNeverOverwritesANewerOne() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        val newer = PageArrays(IntArray(2), intArrayOf(1, 1), emptyMap())
        list.applied(newer, 1, BUILT)
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertSame(newer, list.arrays)
        assertTrue(list.arraysArrived)
    }

    @Test
    fun aRecreatedScreenDuringAnOperationAwaitsItAndDropsTheSavedResults() {
        runner.start(PdfOperationKind.IMPORT, "Importing")
        startup.restore(record(placer = SIGNED, crop = CROPPED, viewer = EDITED, fields = null))
        settle()
        assertFalse("reload" in calls)
        assertTrue(startup.done)
        assertTrue(list.cropAllPages)
        startupShell.arraysArrive(ARRAYS)
        settle()
        operations.onState(runner.state.value)
        runner.finish(FakeResult(null))
        operations.onState(runner.state.value)
        settle()
        assertReload(work.reloads.single(), first = 12, offset = -240, restorePrevious = false, selected = setOf(1, 3), thumbnailsFrom = null)
        assertResults()
    }

    @Test
    fun aSecondRecreationDuringTheStartupRecordsWhereTheListIsGoing() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        assertRecord(EMPTY_LIST, first = 12, offset = -240, selected = setOf(1, 3))
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload(MainListCells(8, null, null, 595f, 842f))
        settle()
        assertEquals(8, list.count)
        assertRecord(EMPTY_LIST, first = 12, offset = -240, selected = setOf(1, 3))
        listShell.runLater()
        list.select(5, checked = true)
        assertRecord(MainScreenSaved.Spot(6, -2, 291), first = 6, offset = -2, selected = setOf(1, 3, 5))
    }

    @Test
    fun aSecondRecreationDuringAnAwaitedOperationRecordsItsSpotAndThenTheReloadAfterIt() {
        runner.start(PdfOperationKind.IMPORT, "Importing")
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        operations.onState(runner.state.value)
        assertRecord(EMPTY_LIST, first = 12, offset = -240, selected = setOf(1, 3))
        runner.finish(FakeResult(MainApplied(ARRAYS, 5, BUILT, listOf(0, 4), cleared = false, pageSizes = null)))
        operations.onState(runner.state.value)
        settle()
        assertRecord(EMPTY_LIST, first = 12, offset = -240, selected = setOf(0, 4))
    }

    @Test
    fun aCancelledAwaitedOperationKeepsItsSpotUntilTheRestoringReload() {
        backup.saveSelection(listOf(2), 5, -7)
        runner.start(PdfOperationKind.ROTATION, "Rotation")
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        operations.onState(runner.state.value)
        runner.cancelled()
        operations.onState(runner.state.value)
        assertRecord(EMPTY_LIST, first = 12, offset = -240, selected = setOf(1, 3))
        settle()
        assertRecord(EMPTY_LIST, first = 5, offset = -7, selected = setOf(2))
    }

    @Test
    fun aClearedWorkspaceAfterAnAwaitedOperationRecordsTheEmptyList() {
        runner.start(PdfOperationKind.DELETE_GROUP, "Deleting")
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        operations.onState(runner.state.value)
        runner.finish(FakeResult(MainApplied(PageArrays(IntArray(0), IntArray(0), emptyMap()), 5, null, emptyList(), cleared = true, pageSizes = null)))
        operations.onState(runner.state.value)
        settle()
        assertRecord(EMPTY_LIST, first = MainScreenSaved.NO_POSITION, offset = 0, selected = null)
    }

    @Test
    fun theSavedResultsWaitForTheStartupAndApplyInTheirOrder() {
        signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
        signatureShell.starts = { operations.sign(it.starter, work::launch) }
        startup.restore(record(placer = SIGNED, crop = CROPPED, viewer = EDITED, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertResults()
        work.releaseReload(MainListCells(2, null, null, 595f, 842f))
        settle()
        listShell.runLater()
        for (slot in 0..1) renderer.draw(state.thumbnails.key(slot))
        listShell.shown = 0..1
        assertResults()
        listShell.frame()
        settle()
        assertEquals(listOf(1), work.started.single().selected)
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN")
        endOperation()
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN", "launch CROP")
        assertEquals(MainChange.Crop(2, PdfCrops.fromDisplay(0f, 0f, 1f, 0.5f, 0), true), work.started.last().change)
        endOperation()
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN", "launch CROP", "viewer $EDITED")
    }

    @Test
    fun aCropResultStartedWhenTheRestoredListShowsKeepsItsCancelAndItsSelection() {
        assertStartedClean(crop = CROPPED, viewer = null, PdfOperationKind.CROP)
    }

    @Test
    fun aViewerResultStartedWhenTheRestoredListShowsKeepsItsCancelAndItsSelection() {
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        assertStartedClean(crop = null, viewer = EDITED, PdfOperationKind.VIEWER_EDIT)
    }

    @Test
    fun aResultWhoseStartupEndsInTheBackgroundStartsOnlyWhenTheScreenIsShownAgain() {
        startup.restore(record(placer = null, crop = CROPPED, viewer = null, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload(MainListCells(2, null, null, 595f, 842f))
        settle()
        listShell.runLater()
        state.stopped()
        for (slot in 0..1) renderer.draw(state.thumbnails.key(slot))
        listShell.shown = 0..1
        listShell.frame()
        settle()
        assertTrue(startup.done)
        assertTrue(work.started.isEmpty())
        state.started()
        settle()
        assertEquals(PdfOperationKind.CROP, work.started.single().kind)
    }

    @Test
    fun aResultArrivingWhileTheSavedPlacerIsReadIsAppliedAfterTheSigning() {
        started()
        list.loaded(MainListCells(2, null, null, 595f, 842f))
        list.select(0, checked = true)
        signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
        signatureShell.hold = CompletableDeferred()
        signatureShell.starts = { operations.sign(it.starter, work::launch) }
        startup.placerArrived(SIGNED)
        settle()
        startup.cropArrived(CROPPED)
        startup.viewerArrived(EDITED)
        settle()
        assertResults("size $SIGNATURE")
        signatureShell.hold?.complete(Unit)
        settle()
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN")
        endOperation()
        elapse(500)
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN", "launch CROP")
    }

    @Test
    fun aFreshStartReadsAWaitingFileBeforeItsReload() {
        state.works.share("one")

        startup.restore(null)

        assertEquals(listOf("read one", "reload"), calls.take(2))
    }

    @Test
    fun aRestoredScreenReadsAWaitingFileOnlyAfterItIsBackWithTheResultsOfTheOtherScreens() {
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        state.works.share("one")
        startup.restore(record(placer = null, crop = CROPPED, viewer = EDITED, fields = null))
        startupShell.arraysArrive(ARRAYS)
        elapse(2_000)
        assertFalse("read one" in calls)

        work.releaseReload()
        elapse(2_000)
        endOperation()
        elapse(2_000)
        assertResults("launch CROP", "viewer $EDITED", "launch VIEWER_EDIT")
        assertFalse("read one" in calls)
        endOperation()
        elapse(500)

        assertTrue("read one" in calls)
    }

    @Test
    fun aRestoredScreenOpensTheChooserWithTheWaitingSignatureOnceItsSelectionIsBack() {
        startupShell.reads = { copying, _ -> state.signatures.reopen(copying) }
        state.works.receive(ChosenSignature(SIGNATURE, again = true))
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload(MainListCells(8, null, null, 595f, 842f))
        settle()
        state.started()
        assertFalse("read signature $SIGNATURE" in calls)
        listShell.runLater()
        for (slot in 0..7) renderer.draw(state.thumbnails.key(slot))
        listShell.shown = 0..7
        listShell.frame()
        elapse(500)

        assertEquals(listOf(1, 3), list.selectedSlots())
        assertTrue("read signature $SIGNATURE" in calls)
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        assertFalse(calls.any { it.startsWith("tell ") })
    }

    @Test
    fun aSharedFileStaysBehindASignatureThatWaitsForTheScreen() =
        assertResultFirst(PdfOperationKind.SIGN, record(placer = SIGNED, crop = null, viewer = null, fields = null))

    @Test
    fun aSharedFileStaysBehindACropThatWaitsForTheScreen() =
        assertResultFirst(PdfOperationKind.CROP, record(placer = null, crop = CROPPED, viewer = null, fields = null))

    @Test
    fun aSharedFileStaysBehindAnEditThatWaitsForTheScreen() =
        assertResultFirst(PdfOperationKind.VIEWER_EDIT, record(placer = null, crop = null, viewer = EDITED, fields = null))

    @Test
    fun aScreenRecreatedUnderAnOpenWindowWaitsForItsAnswer() {
        state.away.open {}
        assertTrue(startup.saved(EMPTY_LIST).away)
        state.away.answered()
        assertFalse(startup.saved(EMPTY_LIST).away)

        startup.restore(record(placer = null, crop = null, viewer = null, fields = null, away = true, awaySeen = true))
        assertEquals(listOf(true, true), startup.saved(EMPTY_LIST).let { listOf(it.away, it.awaySeen) })
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        state.works.share("one")
        elapse(2_000)
        assertTrue(startup.done)
        assertFalse("read one" in calls)

        state.away.answered()
        startup.viewerArrived(EDITED)
        elapse(500)
        assertEquals(listOf("viewer $EDITED", "read one"), calls.filter { it.startsWith("viewer ") || it.startsWith("read ") })
    }

    @Test
    fun aRefusedPlacerSigningLetsTheNextResultFollow() {
        started()
        startup.placerArrived(SIGNED)
        startup.viewerArrived(EDITED)
        settle()
        assertCalls("size $SIGNATURE", "tell SignatureImageInvalid", "viewer $EDITED")
    }

    @Test
    fun aResultArrivingOnABusyScreenIsAppliedOnceItIsFree() {
        started()
        operations.emptyPage()
        startup.viewerArrived(EDITED)
        settle()
        assertResults("launch EMPTY_PAGE")
        endOperation()
        assertResults("launch EMPTY_PAGE", "viewer $EDITED")
    }

    @Test
    fun aResultArrivingWhileTheRunnerIsTakenIsKeptUntilItIsIdle() {
        started()
        runner.start(PdfOperationKind.OPEN, "Opening")
        startup.cropArrived(CROPPED)
        settle()
        assertResults()
        runner.finish(null)
        runner.acknowledge(1)
        settle()
        assertResults("launch CROP")
    }

    @Test
    fun aResultArrivingWhileAPageIsHeldStartsOnlyAfterTheDrop() {
        started()
        list.loaded(MainListCells(3, null, null, 595f, 842f))
        operations.dragStarted()
        startup.cropArrived(CROPPED)
        elapse(2_000)
        assertResults()
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(500)
        assertResults("launch CROP")
    }

    @Test
    fun aSavedPlacementReadAsTheScreenStopsStaysInTheRecordAndSignsWhenTheScreenIsShownAgain() {
        started()
        list.loaded(MainListCells(2, null, null, 595f, 842f))
        list.select(0, checked = true)
        signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
        signatureShell.hold = CompletableDeferred()
        signatureShell.starts = { operations.sign(it.starter, work::launch) }
        startup.placerArrived(SIGNED)
        settle()
        state.stopped()
        signatureShell.hold?.complete(Unit)
        settle()
        assertResults("size $SIGNATURE")
        assertSame(SIGNED, startup.saved(null).placer)
        state.started()
        settle()
        assertResults("size $SIGNATURE", "sign $SIGNATURE RESULT", "launch SIGN")
        assertNull(startup.saved(null).placer)
    }

    @Test
    fun aCancelledPlacerReopensTheChooserAndTheNextResultFollows() {
        started()
        list.loaded(MainListCells(2, null, null, 595f, 842f))
        list.select(1, checked = true)
        signatureShell.files = listOf(MainSignatureFile("/files/Signatures/sign_other.png", "sign_other.png"), MainSignatureFile(SIGNATURE, "sign_label.png"))
        startup.placerArrived(MainPlacerResult.cancelled(SIGNATURE))
        startup.viewerArrived(EDITED)
        assertResults("viewer $EDITED")
        settle()
        val chooser = state.dialogs.shown.single() as MainScreenDialog.SignatureChooser
        assertEquals(SIGNATURE, chooser.selectedSignature?.path)
    }

    @Test
    fun aCropResultTakesItsAllPagesSettingAtOnce() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = null))
        startup.cropArrived(CROPPED)
        assertTrue(list.cropAllPages)
        assertResults()
        startup.cropArrived(MainCropResult(group = 2, quarterTurns = 0, allPages = false, frame = null))
        assertFalse(list.cropAllPages)
    }

    @Test
    fun theWorkspaceIsReadOnlyOnALiveScreenWithPages() {
        startup.checkWorkspace()
        settle()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        startupShell.ending = true
        startup.checkWorkspace()
        settle()
        assertFalse("readWorkspace" in calls)
        startupShell.ending = false
        startup.checkWorkspace()
        settle()
        assertCalls("readWorkspace")
    }

    @Test
    fun theWorkspaceIsNotWatchedWhileAnotherWindowIsOpen() {
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        state.away.open {}
        startup.checkWorkspace()
        elapse(2_000)
        state.away.answered()
        elapse(2_000)
        assertFalse("readWorkspace" in calls)

        startup.checkWorkspace()
        settle()
        assertCalls("readWorkspace")
    }

    @Test
    fun aMissingWorkspaceIsClearedWithAMessage() {
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(ARRAYS, 5, BUILT)
        startupShell.workspace = MainWorkspaceRead(nup = false, parts = true, current = true)
        startup.checkWorkspace()
        settle()
        assertCalls(
            "readWorkspace", "clearWorkspace", "render closeDocuments", "list thumbnailsReset", "render clear", "list removedAll 4",
            "tell WorkspaceCleared"
        )
        assertNull(list.built)
        assertEquals(0, list.positions.size)
    }

    @Test
    fun anOutdatedReadOrAWholeWorkspaceChangesNothing() {
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        startupShell.workspace = MainWorkspaceRead(nup = true, parts = false, current = false)
        startup.checkWorkspace()
        settle()
        startupShell.workspace = MainWorkspaceRead(nup = true, parts = true, current = true)
        startup.checkWorkspace()
        settle()
        assertCalls("readWorkspace", "readWorkspace")
    }

    @Test
    fun aBusyScreenReadsTheWorkspaceHalfASecondLater() {
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        state.works.start(MainWorkKind.READING_FILE) { it.askInputPassword("locked.pdf", wrong = false) }
        startup.checkWorkspace()
        settle()
        elapse(499)
        assertFalse("readWorkspace" in calls)
        state.dialogs.close(MainDialog.PASSWORD)
        elapse(1)
        assertCalls("password true", "password false", "readWorkspace")
    }

    @Test
    fun aWorkspaceFoundMissingWhileTheScreenGotBusyIsReadAgainLater() {
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        startupShell.workspace = MainWorkspaceRead(nup = false, parts = false, current = true)
        val reading = CompletableDeferred<Unit>()
        startupShell.workspaceRead = reading
        startup.checkWorkspace()
        settle()
        val incoming = CompletableDeferred<Unit>()
        state.works.start(MainWorkKind.READING_FILE) { incoming.await() }
        reading.complete(Unit)
        settle()
        assertCalls("readWorkspace")
        incoming.complete(Unit)
        settle()
        elapse(500)
        assertCalls(
            "readWorkspace", "readWorkspace", "clearWorkspace", "render closeDocuments",
            "list thumbnailsReset", "render clear", "list removedAll 4", "tell WorkspaceCleared"
        )
    }

    @Test
    fun aSweptAwayScreenCancelsItsOperationAndClearsAfterItsOwnEnd() {
        runner.start(PdfOperationKind.SIGN, "Signing")
        calls.clear()
        state.destroyed(finishing = true, newest = true)
        assertCalls("render shutdown", "discard 1", "abandonWorkspace")
        var ready: Boolean? = null
        scope.launch { ready = startupShell.ready?.invoke() }
        settle()
        assertNull(ready)
        runner.cancelled()
        settle()
        assertEquals(true, ready)
    }

    @Test
    fun onlyTheNewestSweptAwayScreenClears() {
        state.destroyed(finishing = true, newest = false)
        state.destroyed(finishing = false, newest = true)
        assertCalls("render shutdown", "render shutdown")
        calls.clear()
        state.destroyed(finishing = true, newest = true)
        assertCalls("render shutdown", "abandonWorkspace")
        var ready: Boolean? = null
        scope.launch { ready = startupShell.ready?.invoke() }
        settle()
        assertEquals(true, ready)
    }

    @Test
    fun aDestroyedScreenStoresItsFieldsAndStartsNothing() {
        started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(ARRAYS, 5, BUILT)
        fields.onFocus(MainField.ROWS, focused = true)
        fields.enter(MainField.ROWS, "3")
        state.destroyed(finishing = false, newest = true)
        fields.onFocus(MainField.ROWS, focused = false)
        operations.emptyPage()
        settle()
        assertTrue(work.started.isEmpty())
        assertFalse(state.isAlive)
        assertEquals("3", storedRows())
    }

    @Test
    fun pausingStoresTheFieldsOnlyWithoutALongOperation() {
        started()
        fields.enter(MainField.ROWS, "3")
        state.paused()
        assertEquals("3", storedRows())
        operations.emptyPage()
        fields.enter(MainField.ROWS, "4")
        state.paused()
        assertEquals("3", storedRows())
    }

    @Test
    fun theRecordCarriesTheShownFieldsAndTheFocusedLayoutField() {
        fields.onFocus(MainField.ROWS, focused = true)
        fields.enter(MainField.ROWS, "3")
        fields.onPassword(true)
        val record = startup.saved(MainScreenSaved.Spot(4, -8, 12))
        val saved = requireNotNull(record.fields)
        assertEquals(listOf("3", "1", "0"), listOf(saved.rows, saved.columns, saved.margin))
        assertEquals(listOf(false, true), listOf(saved.landscape, saved.password))
        assertEquals(MainField.ROWS, saved.focus)
        assertEquals("1", saved.entered)
        assertNull(record.placer)
        fields.onFocus(MainField.ROWS, focused = false)
        fields.onFocus(MainField.X, focused = true)
        assertNull(startup.saved(null).fields?.focus)
    }

    @Test
    fun restoringTheRecordTakesTheFieldsAndLocalizesADefaultFileName() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", focus = null, entered = null, name = "Label_1_", landscape = true)))
        assertEquals(listOf("3", "1", "0", "10", "20"), listOf(fields.rows, fields.columns, fields.margin, fields.x, fields.y))
        assertEquals("Sheet_1_", fields.name)
        assertEquals(listOf(true, true, true), listOf(fields.landscape, fields.frame, fields.password))
        assertEquals(ScaleMode.FIT, fields.scale)
        assertEquals(0, store.writes)
    }

    @Test
    fun anOwnFileNameIsRestoredAsItWas() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("2", focus = null, entered = null, name = "Own_[YYYY]", landscape = false)))
        assertEquals("Own_[YYYY]", fields.name)
    }

    @Test
    fun aFieldLeftByTheRecreationIsRebuiltAfterTheStartup() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        state.resumed()
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertTrue(work.started.isEmpty())
        work.releaseReload()
        settle()
        val start = work.started.single()
        assertEquals(PdfOperationKind.LAYOUT, start.kind)
        assertEquals(3, start.layout.rows)
    }

    @Test
    fun aFieldLeftByTheRecreationWaitsForTheResume() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        settle()
        assertTrue(work.started.isEmpty())
        state.resumed()
        assertEquals(PdfOperationKind.LAYOUT, work.started.single().kind)
        state.resumed()
        assertEquals(1, work.started.size)
    }

    @Test
    fun aFieldLeftByTheRecreationWaitsUntilTheScreenIsStartedAgain() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        startupShell.arraysArrive(ARRAYS)
        settle()
        state.resumed()
        state.stopped()
        work.releaseReload()
        settle()
        assertTrue(work.started.isEmpty())
        state.started()
        settle()
        assertEquals(PdfOperationKind.LAYOUT, work.started.single().kind)
    }

    @Test
    fun aFieldLeftDuringARunningOperationIsRebuiltAfterIt() {
        runner.start(PdfOperationKind.IMPORT, "Importing")
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        startupShell.arraysArrive(ARRAYS)
        settle()
        operations.onState(runner.state.value)
        state.resumed()
        settle()
        assertTrue(work.started.isEmpty())
        runner.finish(FakeResult(null))
        operations.onState(runner.state.value)
        settle()
        assertEquals(PdfOperationKind.LAYOUT, work.started.single().kind)
    }

    @Test
    fun anUnchangedFieldLeftByTheRecreationRebuildsNothing() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("2", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        state.resumed()
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        settle()
        assertTrue(work.started.isEmpty())
    }

    @Test
    fun aRebuildThatStillWaitedAtTheRecreationIsDoneAfterIt() {
        startup.restore(
            record(placer = null, crop = null, viewer = null, fields = savedFields("3", null, null, name = "Label_2_", landscape = false, rebuilds = true))
        )
        assertEquals(true, startup.saved(null).fields?.rebuilds)
        state.resumed()
        startupShell.arraysArrive(ARRAYS)
        settle()
        assertTrue(work.started.isEmpty())
        work.releaseReload()
        settle()
        val start = work.started.single()
        assertEquals(PdfOperationKind.LAYOUT, start.kind)
        assertEquals(3, start.layout.rows)
        assertEquals(false, startup.saved(null).fields?.rebuilds)
    }

    @Test
    fun aRebuildThatStillWaitedAtTheRecreationIsDroppedIfItsLayoutIsAlreadyBuilt() {
        startup.restore(
            record(placer = null, crop = null, viewer = null, fields = savedFields("2", null, null, name = "Label_2_", landscape = false, rebuilds = true))
        )
        state.resumed()
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        elapse(2_000)
        assertTrue(work.started.isEmpty())
    }

    @Test
    fun aFieldLeftUnchangedDoesNotHideTheRebuildThatStillWaited() {
        startup.restore(
            record(
                placer = null, crop = null, viewer = null,
                fields = savedFields("3", MainField.COLUMNS, "1", name = "Label_2_", landscape = false, rebuilds = true)
            )
        )
        state.resumed()
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload()
        settle()
        assertEquals(3, work.started.single().layout.rows)
    }

    @Test
    fun theRecordCarriesARebuildAsLongAsItWaits() {
        started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(ARRAYS, 5, fields.layout())
        fields.onFocus(MainField.ROWS, focused = true)
        fields.enter(MainField.ROWS, "3")
        assertEquals(false, startup.saved(null).fields?.rebuilds)
        operations.emptyPage()
        fields.onFocus(MainField.ROWS, focused = false)

        val waiting = requireNotNull(startup.saved(null).fields)
        assertNull(waiting.focus)
        assertTrue(waiting.rebuilds)
        runner.finish(FakeResult(null))
        operations.onState(runner.state.value)
        elapse(2_000)
        assertEquals(listOf(PdfOperationKind.EMPTY_PAGE, PdfOperationKind.LAYOUT), work.started.map { it.kind })
        assertEquals(false, startup.saved(null).fields?.rebuilds)
    }

    @Test
    fun aSecondRecreationKeepsTheUnappliedLeave() {
        startup.restore(record(placer = null, crop = null, viewer = null, fields = savedFields("3", MainField.ROWS, "2", name = "Label_2_", landscape = false)))
        fields.onFocus(MainField.ROWS, focused = true)
        val saved = requireNotNull(startup.saved(null).fields)
        assertEquals(MainField.ROWS, saved.focus)
        assertEquals("2", saved.entered)
    }

    private fun started() {
        startup.restore(null)
        settle()
        work.releaseReload()
        settle()
        calls.clear()
    }

    private fun assertResultFirst(kind: PdfOperationKind, record: MainScreenSaved) {
        signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
        signatureShell.starts = { operations.sign(it.starter, work::launch) }
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        startup.restore(record)
        startupShell.arraysArrive(ARRAYS)
        state.stopped()
        work.releaseReload()
        elapse(2_000)
        list.loaded(MainListCells(2, null, null, 595f, 842f))
        list.select(0, checked = true)
        assertTrue(startup.done)

        state.works.share("one")
        elapse(2_000)
        assertFalse("read one" in calls)
        state.started()
        elapse(2_000)
        assertEquals(kind, work.started.single().kind)
        assertFalse("read one" in calls)
        endOperation()
        elapse(500)

        assertTrue("read one" in calls)
    }

    private fun assertStartedClean(crop: MainCropResult?, viewer: String?, kind: PdfOperationKind) {
        startup.restore(record(placer = null, crop = crop, viewer = viewer, fields = null))
        startupShell.arraysArrive(ARRAYS)
        settle()
        work.releaseReload(MainListCells(2, null, null, 595f, 842f))
        settle()
        listShell.runLater()
        for (slot in 0..1) renderer.draw(state.thumbnails.key(slot))
        listShell.shown = 0..1
        calls.clear()
        listShell.frame()
        val start = work.started.single()
        assertEquals(kind, start.kind)
        assertEquals(listOf(1), start.selected)
        assertEquals(true, operations.operationWindow?.cancelEnabled)
        val saved = backup.read(defaultPosition = 0)
        assertEquals(setOf(1), saved.selected)
        assertEquals(listOf(3, -12), listOf(saved.first, saved.offset))
    }

    private fun endOperation() {
        runner.finish(FakeResult(null))
        operations.onState(runner.state.value)
        settle()
    }

    private fun settle() = scheduler.runCurrent()

    private fun elapse(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }

    private fun storedRows(): String = MainSettings.readCurrent(store, MainSettings.ROWS, TEMPLATES)

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls.toList())

    private fun assertResults(vararg expected: String) = assertEquals(
        expected.toList(),
        calls.filter { it.startsWith("sign ") || it.startsWith("size ") || it.startsWith("viewer ") || it.startsWith("launch ") }
    )

    private fun assertReload(reload: MainReload, first: Int?, offset: Int, restorePrevious: Boolean, selected: Set<Int>?, thumbnailsFrom: Int?) {
        assertEquals(first, reload.first)
        assertEquals(offset, reload.offset)
        assertEquals(restorePrevious, reload.restorePrevious)
        assertEquals(selected, reload.selected)
        assertEquals(thumbnailsFrom, reload.thumbnailsFrom)
    }

    private fun assertRecord(live: MainScreenSaved.Spot, first: Int, offset: Int, selected: Set<Int>?) {
        val record = startup.saved(live)
        assertEquals(listOf(first, offset, live.rootScroll), record.spot?.let { listOf(it.first, it.offset, it.rootScroll) })
        assertEquals(selected, record.selected)
    }

    private fun record(
        placer: MainPlacerResult?,
        crop: MainCropResult?,
        viewer: String?,
        fields: MainSavedFields?,
        away: Boolean = false,
        awaySeen: Boolean = false,
        defaultPosition: Int? = null,
        operation: MainSavedOperation? = null,
        first: Int = 12
    ) = MainScreenSaved(
        spot = MainScreenSaved.Spot(first, -240, 291),
        selection = PageSelection.of(8, listOf(1, 3)).toLongArray(),
        built = BUILT,
        savePath = null,
        saveName = null,
        placer = placer,
        crop = crop,
        viewerResult = viewer,
        fields = fields,
        away = away,
        awaySeen = awaySeen,
        defaultPosition = defaultPosition,
        operation = operation
    )

    private fun savedFields(
        rows: String,
        focus: MainField?,
        entered: String?,
        name: String,
        landscape: Boolean,
        rebuilds: Boolean = false
    ) = MainSavedFields(
        rows = rows,
        columns = "1",
        margin = "0",
        x = "10",
        y = "20",
        name = name,
        landscape = landscape,
        frame = true,
        scale = ScaleMode.FIT,
        password = true,
        focus = focus,
        entered = entered,
        rebuilds = rebuilds
    )

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = TEMPLATES
        override val languages = listOf(FileNameTemplates("Label_1_", "Label_2_"), TEMPLATES)
        override var hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }
    }

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, SettingsValue>()
        var writes = 0

        override fun text(key: String): String? = (values[key] as? SettingsValue.Text)?.text

        override fun number(key: String): Int? = (values[key] as? SettingsValue.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? SettingsValue.Flag)?.flag

        override fun write(values: Map<String, SettingsValue>) {
            writes++
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val SIGNATURE = "/files/Signatures/sign_label.png"
        const val EDITED = "content://example/cache/edited.pdf"
        val EMPTY_LIST = MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, 291)
        val TEMPLATES = FileNameTemplates("Sheet_1_", "Sheet_2_")
        val BUILT = NupConfig(
            rows = 2,
            cols = 1,
            marginMm = 0,
            isLandscape = false,
            drawFrame = true,
            scaleIndividually = true,
            fitIndividually = true
        )
        val ARRAYS = PageArrays(IntArray(2), intArrayOf(9, 3), emptyMap())
        val SIGNED = MainPlacerResult(
            saved = true,
            xMm = 12f,
            yMm = 30f,
            signaturePath = SIGNATURE,
            dpiIndex = 1,
            scanEffect = false,
            grayscale = true
        )
        val CROPPED = MainCropResult(group = 2, quarterTurns = 0, allPages = true, frame = floatArrayOf(0f, 0f, 1f, 0.5f))
    }
}
