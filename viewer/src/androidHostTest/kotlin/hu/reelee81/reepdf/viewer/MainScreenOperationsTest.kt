package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.ProgressMath
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenOperationsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val shell = FakeShell(calls)
    private val backup = MainOperationBackup()
    private val profiles = FakeProfiles()
    private val listShell = FakeListShell(calls)
    private val state = MainScreenState(
        scope, FakeSettings(), profiles, shell, runner, work, FakeStartup(calls), backup, FakeDialogShell(calls), FakeSignatureShell(calls), listShell,
        FakeRenderer(calls), "3.35"
    )
    private val operations = state.operations
    private val list = state.list
    private val fields = state.fields

    init {
        fields.loadCurrent()
        state.started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()), 5, fields.layout())
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aTapShowsTheWindowLocksAndStartsWithTheShownLayoutTheArraysAndTheSelection() {
        list.select(1, checked = true)
        operations.rotate(2)
        assertCalls("acceptProgress", "resetProgress", "layer true", "showOperation", "lock", "render cancelAll", "launch ROTATION", "start 1")
        val start = work.started.single()
        assertEquals(PdfOperationKind.ROTATION, start.kind)
        assertEquals("ROTATION", start.message)
        assertEquals(MainChange.Rotate(listOf(2)), start.change)
        assertEquals(fields.layout(), start.layout)
        assertSame(list.arrays, start.arrays)
        assertEquals(1, start.per)
        assertEquals(5, start.defaultPosition)
        assertEquals(listOf(1), start.selected)
        assertTrue(operations.operationShown)
        assertTrue(operations.blocked)
        val saved = backup.read(defaultPosition = 0)
        assertEquals(setOf(1), saved.selected)
        assertEquals(3, saved.first)
        assertEquals(-12, saved.offset)
        assertEquals(5, saved.defaultPosition)
    }

    @Test
    fun everyChangeStartsWithItsOwnChangeAndDefaultPosition() {
        list.select(3, checked = true)
        list.select(1, checked = true)
        assertChange(MainChange.Rotate(listOf(1, 3)), 5) { operations.rotateSelected() }
        assertChange(MainChange.DeleteGroups(listOf(0)), 5) { operations.delete(0) }
        assertChange(MainChange.DeleteGroups(listOf(1, 3)), 5) { operations.deleteSelected() }
        assertChange(MainChange.Position(listOf(0, 2), 7), MainPages.defaultAfterPosition(false, 7, 5)) {
            operations.position(listOf(0, 2), 7, fromMainWindow = false)
        }
        assertChange(MainChange.Position(listOf(1, 3), 8), MainPages.defaultAfterPosition(true, 8, 5)) {
            operations.position(listOf(1, 3), 8, fromMainWindow = true)
        }
        assertChange(MainChange.Crop(2, CROP, allPages = true), 5) { operations.crop(2, CROP, allPages = true) }
        assertChange(MainChange.AddEmptyPage, 5) { operations.emptyPage() }
        assertChange(MainChange.Reorder(listOf(3, 2, 1, 0)), 5) { operations.reorder(listOf(3, 2, 1, 0)) }
        assertChange(MainChange.Rebuild(1, resetPositions = false), 5) { operations.rebuild(null, MainStarter.FIELDS) }
        assertChange(MainChange.Rebuild(1, resetPositions = true), 9) { operations.rebuild(9, MainStarter.FIELDS) }
        assertEquals(
            listOf(
                PdfOperationKind.ROTATION,
                PdfOperationKind.DELETE_GROUP,
                PdfOperationKind.DELETE_SELECTED,
                PdfOperationKind.POSITION,
                PdfOperationKind.POSITION,
                PdfOperationKind.CROP,
                PdfOperationKind.EMPTY_PAGE,
                PdfOperationKind.REORDER,
                PdfOperationKind.LAYOUT,
                PdfOperationKind.LAYOUT
            ),
            work.started.map { it.kind }
        )
    }

    @Test
    fun thePositionDialogReadsTheListAndStartsThePositionChange() {
        list.applied(PageArrays(IntArray(4), intArrayOf(5, 5, 1, 5), emptyMap()), 5, fields.layout())
        val dialogs = state.dialogs
        dialogs.openPosition(listOf(1, 2), fromMainWindow = false)
        assertEquals(0, (dialogs.shown.single() as MainScreenDialog.Position).mark)
        dialogs.close(MainDialog.POSITION)
        dialogs.openPosition(listOf(0, 1), fromMainWindow = true)
        assertEquals(5, (dialogs.shown.single() as MainScreenDialog.Position).mark)
        assertChange(MainChange.Position(listOf(0, 1), 2), MainPages.defaultAfterPosition(true, 2, 5)) {
            dialogs.selectPosition(2)
            dialogs.acceptPosition()
        }
        assertFalse(dialogs.isOpen(MainDialog.POSITION))
        dialogs.openPosition(listOf(2), fromMainWindow = false)
        assertChange(MainChange.Position(listOf(2), 9), MainPages.defaultAfterPosition(false, 9, 5)) {
            dialogs.selectPosition(9)
            dialogs.acceptPosition()
        }
    }

    @Test
    fun theReorderSavesTheSelectionOfItsLiftAndTheOthersTheirOwn() {
        list.select(2, checked = true)
        operations.dragStarted()
        list.select(0, checked = true)
        list.dragMoved(1, 3)
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertEquals(PdfOperationKind.REORDER, work.started.single().kind)
        assertEquals(setOf(2), backup.read(defaultPosition = 0).selected)
        finish(null)
        started { operations.rotate(0) }
        assertEquals(2, list.selectedCount)
        assertEquals(list.selectedSlots().toSet(), backup.read(defaultPosition = 0).selected)
    }

    @Test
    fun aCancelBeforeTheWorkSavedAnythingRestoresTheSelectionAndTheSpot() {
        list.select(1, checked = true)
        list.select(3, checked = true)
        listShell.spot = MainListSpot(2, -30)
        operations.rotate(0)
        operations.cancelPressed()
        operations.onState(runner.state.value)
        runner.cancelled()
        operations.onState(runner.state.value)
        assertReload(MainReload(2, -30, restorePrevious = true, selected = setOf(1, 3), thumbnailsFrom = 0))
    }

    @Test
    fun aDragStartSavesTheSelectionAndTheSpotThatItsReorderKeeps() {
        list.select(2, checked = true)
        listShell.spot = MainListSpot(5, -7)
        operations.dragStarted()
        assertTrue(list.dragging)
        listShell.spot = MainListSpot(0, 0)
        list.dragMoved(0, 1)
        assertTrue(list.dragEnded())
        operations.reorder(requireNotNull(list.takeReorder()))
        val saved = backup.read(defaultPosition = 0)
        assertEquals(setOf(2), saved.selected)
        assertEquals(5, saved.first)
        assertEquals(-7, saved.offset)
    }

    @Test
    fun aDropAfterAMoveStartsTheReorderThenShowsTheButtons() {
        operations.dragStarted()
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        calls.clear()
        operations.dropped(changed = true)
        val start = work.started.single()
        assertEquals(PdfOperationKind.REORDER, start.kind)
        assertEquals(MainChange.Reorder(listOf(1, 2, 0, 3)), start.change)
        assertFalse(list.dragging)
        assertNull(list.takeReorder())
        assertEquals(listOf("showButtons", "maybeRecreate"), calls.takeLast(2))
    }

    @Test
    fun aDropWhoseReorderCannotStartPutsThePagesBack() {
        val before = shownOrder()
        operations.dragStarted()
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        assertEquals(listOf(1, 2, 0, 3), shownOrder())
        runner.start(PdfOperationKind.ROTATION, "Busy")
        calls.clear()
        operations.dropped(changed = true)
        assertTrue(work.started.isEmpty())
        assertEquals(before, shownOrder())
        assertFalse(list.dragging)
        assertNull(list.takeReorder())
        assertEquals(listOf("showButtons", "maybeRecreate"), calls.takeLast(2))
    }

    @Test
    fun aDropWithoutAMoveShowsTheButtonsAndRunsADeferredRecreation() {
        operations.dragStarted()
        assertTrue(operations.defersRecreation)
        assertFalse(list.dragEnded())
        assertFalse(operations.defersRecreation)
        calls.clear()
        operations.dropped(changed = false)
        assertTrue(work.started.isEmpty())
        assertFalse(list.dragging)
        assertCalls("showButtons", "maybeRecreate")
    }

    @Test
    fun aChangeWithoutSourcePartsStartsNothingButTheEmptyPageAsksForAPage() {
        work.hasSourceParts = false
        operations.rotate(0)
        operations.emptyPage()
        assertTrue(work.started.isEmpty())
        assertCalls("tell SelectAPage")
        assertTrue(operations.rebuild(null, MainStarter.FIELDS))
    }

    @Test
    fun theOtherKindsStartWithTheirOwnTextAndTheSameSnapshot() {
        list.select(0, checked = true)
        val kinds = listOf(
            PdfOperationKind.IMPORT,
            PdfOperationKind.VIEWER_EDIT,
            PdfOperationKind.OPEN,
            PdfOperationKind.PRINT,
            PdfOperationKind.SEND,
            PdfOperationKind.SAVE_EXPORT,
            PdfOperationKind.SAVE_WRITE
        )
        for (kind in kinds) {
            val start = started { operations.start(kind, MainStarter.RESULT, work::launch) }
            assertEquals(kind, start.kind)
            assertEquals(MainOperations.progressText(kind).name, start.message)
            assertNull(start.change)
            assertEquals(list.built, start.built)
            assertEquals(listOf(0), start.selected)
            assertEquals(5, start.defaultPosition)
        }
    }

    @Test
    fun aSignStartsWithTheSortedGroupsOfTheSelection() {
        list.dragStarted()
        list.dragMoved(0, 3)
        list.dragEnded()
        list.takeReorder()
        list.dragFinished()
        list.select(3, checked = true)
        list.select(1, checked = true)
        operations.sign(MainStarter.USER, work::launch)
        val start = work.started.single()
        assertEquals(PdfOperationKind.SIGN, start.kind)
        assertEquals(listOf(1, 3), start.selected)
        assertEquals(listOf(0, 2), start.groups)
    }

    @Test
    fun aSignWithoutSelectionOrWorkFilesAsksForAPage() {
        operations.sign(MainStarter.USER, work::launch)
        list.select(0, checked = true)
        shell.hasWorkFile = false
        operations.sign(MainStarter.USER, work::launch)
        shell.hasWorkFile = true
        work.hasSourceParts = false
        operations.sign(MainStarter.USER, work::launch)
        assertTrue(work.started.isEmpty())
        assertCalls("tell SelectAPage", "tell SelectAPage", "tell SelectAPage")
    }

    @Test
    fun aRefusedStartTouchesNothingOfTheRunningOperation() {
        list.select(0, checked = true)
        operations.rotate(0)
        calls.clear()
        operations.rotate(1)
        assertFalse(operations.rebuild(null, MainStarter.FIELDS))
        assertFalse(operations.start(PdfOperationKind.PRINT, MainStarter.RESULT, work::launch))
        operations.sign(MainStarter.RESULT, work::launch)
        assertCalls()
        assertEquals(1, work.started.size)
        assertTrue(operations.operationShown)
        assertTrue(operations.blocked)
        assertFalse(operations.rebuilding)
    }

    @Test
    fun aBlockingWindowRefusesEveryStartEvenWithAnIdleRunner() {
        operations.showUpdate(null)
        calls.clear()
        operations.rotate(0)
        assertFalse(operations.rebuild(4, MainStarter.FIELDS))
        assertCalls()
        operations.hideUpdate()
        assertTrue(operations.rebuild(4, MainStarter.FIELDS))
    }

    @Test
    fun aHeldPageHoldsBackEveryStartButItsOwnReorder() {
        list.select(0, checked = true)
        operations.dragStarted()
        list.dragMoved(0, 2)
        operations.rotate(0)
        operations.emptyPage()
        assertFalse(operations.start(PdfOperationKind.OPEN, MainStarter.USER, work::launch))
        assertFalse(operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING, work::launch))
        assertFalse(operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch))
        operations.crop(1, null, allPages = false)
        operations.sign(MainStarter.RESULT, work::launch)
        assertFalse(operations.rebuild(null, MainStarter.FIELDS))
        assertFalse(operations.rebuild(9, MainStarter.FIELDS))
        assertTrue(work.started.isEmpty())
        for (starter in MainStarter.entries) assertEquals("$starter", starter == MainStarter.DRAG, operations.canStart(starter))
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertEquals(listOf(PdfOperationKind.REORDER), work.started.map { it.kind })
    }

    @Test
    fun aTapDuringAProfileLoadWorkStartsNothing() {
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        fields.loadProfile(SettingsProfile.ONE)
        operations.rotate(0)
        operations.start(PdfOperationKind.PRINT, MainStarter.USER, work::launch)
        assertTrue(work.started.isEmpty())
        editor.complete(Unit)
        assertTrue(work.started.isEmpty())
        operations.rotate(0)
        assertEquals(1, work.started.size)
    }

    @Test
    fun aRefusedLaunchUndoesOnlyItsOwnSteps() {
        work.refusesLaunch = true
        assertFalse(operations.rebuild(null, MainStarter.FIELDS))
        assertCalls(
            "acceptProgress", "resetProgress", "layer true", "showOperation", "lock", "render cancelAll", "launch LAYOUT",
            "hideWindows", "layer false", "unlock"
        )
        assertFalse(operations.rebuilding)
        assertFalse(operations.blocked)
        calls.clear()
        listShell.shown = 0..0
        state.thumbnails.requestShown()
        assertTrue("render request ${state.thumbnails.key(0)} 0" in calls)
    }

    @Test
    fun anAppliedChangeHandsOverAndAcknowledgesOnlyWhenTheListShows() {
        list.select(1, checked = true)
        operations.rotate(1)
        calls.clear()
        val arrays = PageArrays(intArrayOf(0, 3, 0, 0), IntArray(4) { 5 }, emptyMap())
        finish(MainApplied(arrays, 6, fields.layout(), listOf(1), cleared = false, pageSizes = null))
        assertCalls(
            "handOver 1", "continueProgress", "render closeDocuments", "list thumbnailsReset", "render clear", "list removedAll 4", "reload",
            "showButtons", "unlock"
        )
        assertSame(arrays, list.arrays)
        assertEquals(6, list.defaultPosition)
        assertReload(MainReload(null, 0, restorePrevious = true, selected = setOf(1), thumbnailsFrom = ProgressMath.THUMBNAIL_PHASE_START))
        assertTrue(operations.blocked)
        assertTrue(operations.handedOver)
        calls.clear()
        work.releaseReload()
        assertCalls("showButtons", "hideWindows", "layer false", "unlock", "acknowledge 1")
        assertFalse(operations.blocked)
        assertFalse(operations.handedOver)
        assertEquals(PdfOperationState.Idle, runner.state.value)
    }

    @Test
    fun aRecordDuringTheReloadAfterAnOperationCarriesItsTarget() {
        list.select(1, checked = true)
        operations.rotate(1)
        finish(MainApplied(list.arrays, 5, fields.layout(), listOf(1), cleared = false, pageSizes = null))
        assertEquals(0, list.count)
        assertRecord(MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, 40), listOf(3, -12, 40), setOf(1))
        work.releaseReload(MainListCells(4, null, null, 595f, 842f))
        assertRecord(MainScreenSaved.Spot(MainScreenSaved.NO_POSITION, 0, 40), listOf(3, -12, 40), setOf(1))
        listShell.runLater()
        list.select(2, checked = true)
        assertRecord(MainScreenSaved.Spot(8, -1, 40), listOf(8, -1, 40), setOf(1, 2))
    }

    @Test
    fun aDeleteOfTheSelectedRemovesItsSlotsAndDropsTheSelection() {
        list.select(0, checked = true)
        list.select(2, checked = true)
        operations.deleteSelected()
        calls.clear()
        finish(MainApplied(PageArrays(IntArray(2), IntArray(2) { 5 }, emptyMap()), 5, fields.layout(), listOf(0), cleared = false, pageSizes = null))
        assertTrue("list removed [2, 0]" in calls)
        assertReload(MainReload(null, 0, restorePrevious = true, selected = null, thumbnailsFrom = ProgressMath.THUMBNAIL_PHASE_START))
    }

    @Test
    fun aSignRefreshesTheChecksAndAnImportWarnsOnlyAfterTheListShows() {
        list.select(0, checked = true)
        operations.sign(MainStarter.USER, work::launch)
        finish(MainApplied(list.arrays, 5, fields.layout(), listOf(0), cleared = false, pageSizes = null))
        assertTrue("refreshChecks" in calls)
        assertReload(MainReload(null, 0, restorePrevious = true, selected = null, thumbnailsFrom = ProgressMath.THUMBNAIL_PHASE_START))
        work.releaseReload()
        operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING, work::launch)
        finish(MainApplied(list.arrays, 5, fields.layout(), listOf(0), cleared = false, pageSizes = null))
        assertFalse("importWarnings" in calls)
        work.releaseReload()
        assertEquals("importWarnings", calls.last())
    }

    @Test
    fun anEmptyResultAcknowledgesAndAsksForAPageOnlyAfterAnEmptyPage() {
        operations.emptyPage()
        calls.clear()
        finish(null)
        assertCalls("acknowledge 1", "tell SelectAPage", "hideWindows", "layer false", "unlock")
        operations.rotate(0)
        calls.clear()
        finish(null)
        assertCalls("acknowledge 2", "hideWindows", "layer false", "unlock")
        assertTrue(work.reloads.isEmpty())
    }

    @Test
    fun aClearedResultClearsTheWorkspaceAndTheArrays() {
        operations.delete(0)
        calls.clear()
        finish(MainApplied(PageArrays(IntArray(0), IntArray(0), emptyMap()), 5, null, emptyList(), cleared = true, pageSizes = null))
        assertCalls("acknowledge 1", "clearWorkspace", "list removedAll 4", "showButtons", "hideWindows", "layer false", "unlock")
        assertEquals(0, list.positions.size)
        assertTrue(work.reloads.isEmpty())
    }

    @Test
    fun aFailureOnlyReportsWhenTheKindKeptTheSource() {
        operations.rotate(0)
        calls.clear()
        fail()
        assertCalls("acknowledge 1", "tell OperationFailed(failure=ROTATION, reason=broken)", "hideWindows", "layer false", "unlock")
        assertFalse(operations.updateShown)
    }

    @Test
    fun aFailureOfASourceRewriteRestoresTheBackup() {
        operations.delete(0)
        calls.clear()
        fail()
        assertCalls(
            "acknowledge 1", "tell OperationFailed(failure=DELETE_GROUP, reason=broken)",
            "hideWindows", "layer false", "notify Updating ${MainOperations.PROGRESS_NONE}", "resetProgress", "layer true",
            "cancelProgress", "readArrays", "render closeDocuments", "list thumbnailsReset", "render clear", "acceptProgress", "list removedAll 4", "reload"
        )
        assertTrue(operations.updateShown)
        calls.clear()
        work.releaseReload()
        assertCalls("showButtons", "unlock", "hideUpdate", "layer false")
        assertFalse(operations.updateShown)
        assertFalse(operations.blocked)
    }

    @Test
    fun theCancelOfARebuildRestoresTheBackedUpLayoutAndSelection() {
        list.select(2, checked = true)
        fields.onText(MainField.ROWS, "2")
        operations.rebuild(null, MainStarter.FIELDS)
        work.arraysRead = MainArraysRead(PageArrays(intArrayOf(1, 0, 0, 0), IntArray(4) { 5 }, emptyMap()), workspaceLeft = true)
        calls.clear()
        operations.cancelPressed()
        assertCalls("cancel 1", "hideWindows", "layer false", "notify Updating ${MainOperations.PROGRESS_NONE}", "resetProgress", "layer true")
        operations.onState(runner.state.value)
        calls.clear()
        runner.cancelled()
        operations.onState(runner.state.value)
        assertCalls(
            "handOver 1", "cancelProgress", "readArrays", "render closeDocuments", "list thumbnailsReset", "render clear", "acceptProgress",
            "list removedAll 4", "reload"
        )
        assertEquals("1", fields.rows)
        assertEquals(fields.layout(), list.built)
        assertEquals(listOf(1, 0, 0, 0), list.rotation.toList())
        assertReload(MainReload(3, -12, restorePrevious = true, selected = setOf(2), thumbnailsFrom = 0))
        calls.clear()
        work.releaseReload()
        assertCalls("showButtons", "unlock", "hideUpdate", "layer false", "acknowledge 1")
        assertFalse(operations.updateShown)
    }

    @Test
    fun theCancelOfAnotherKindKeepsTheFieldsAndClearsTheArraysWithoutAWorkspace() {
        fields.onText(MainField.ROWS, "2")
        operations.rotate(0)
        work.arraysRead = MainArraysRead(null, workspaceLeft = false)
        operations.cancelPressed()
        runner.cancelled()
        operations.onState(runner.state.value)
        assertEquals("2", fields.rows)
        assertEquals(0, list.positions.size)
    }

    @Test
    fun aFreshStartDiscardsTheOperationOfTheFinishedScreen() {
        runner.start(PdfOperationKind.SIGN, "Signing")
        calls.clear()
        operations.freshStart()
        operations.onState(runner.state.value)
        assertCalls("cancel 1", "notify Updating ${MainOperations.PROGRESS_NONE}", "resetProgress", "layer true", "lock", "render cancelAll")
        calls.clear()
        runner.cancelled()
        operations.onState(runner.state.value)
        assertCalls("acknowledge 1", "clearWorkspace", "hideUpdate", "layer false", "unlock", "showButtons")
        assertFalse(operations.blocked)
    }

    @Test
    fun aFreshStartAcknowledgesAnEndedOperationAndClearsTheWorkspace() {
        runner.start(PdfOperationKind.PRINT, "Print")
        runner.finish(null)
        calls.clear()
        operations.freshStart()
        assertCalls("acknowledge 1", "clearWorkspace")
        calls.clear()
        operations.freshStart()
        assertCalls("clearWorkspace")
    }

    @Test
    fun aRecreatedScreenTakesOverTheRunningOperationAndReloadsItsSpot() {
        runner.start(PdfOperationKind.ROTATION, "Rotation")
        operations.awaitOperation(MainListSpot(7, -3, setOf(2)))
        calls.clear()
        operations.onState(runner.state.value)
        operations.onState(runner.state.value)
        assertCalls("acceptProgress", "resetProgress", "layer true", "showOperation", "lock", "render cancelAll")
        calls.clear()
        finish(null)
        assertCalls("acknowledge 1", "hideWindows", "layer false", "unlock", "list removedAll 4", "reload")
        assertReload(MainReload(7, -3, restorePrevious = false, selected = setOf(2)))
    }

    @Test
    fun aRecreatedScreenTakesOverACancellingOperationWithTheUpdateWindow() {
        runner.start(PdfOperationKind.ROTATION, "Rotation")
        runner.cancel(1)
        calls.clear()
        operations.onState(runner.state.value)
        assertCalls("notify Updating ${MainOperations.PROGRESS_NONE}", "resetProgress", "layer true", "lock", "render cancelAll")
        assertTrue(operations.updateShown)
        assertFalse(operations.operationShown)
    }

    @Test
    fun anOutputHandsItsResultToTheShell() {
        operations.start(PdfOperationKind.PRINT, MainStarter.USER, work::launch)
        calls.clear()
        finish(null)
        assertCalls("acknowledge 1", "hideWindows", "layer false", "unlock", "deliver PRINT")
    }

    @Test
    fun aSaveWriteDropsItsTargetAndReportsTheSaveOrTheFailure() {
        operations.saveTargetAsked("/cache/out.pdf", "out.pdf")
        operations.start(PdfOperationKind.SAVE_WRITE, MainStarter.RESULT, work::launch)
        calls.clear()
        finish(null)
        assertCalls("cleanupAfterSave", "acknowledge 1", "hideWindows", "layer false", "unlock", "tell PdfSaved", "maybeRecreate")
        assertNull(operations.pendingSavePath)
        assertNull(operations.pendingSaveName)
        operations.saveTargetAsked("/cache/out.pdf", "out.pdf")
        operations.start(PdfOperationKind.SAVE_WRITE, MainStarter.RESULT, work::launch)
        calls.clear()
        fail()
        assertCalls(
            "cleanupAfterSave", "acknowledge 2", "tell OperationFailed(failure=GENERATE, reason=broken)",
            "hideWindows", "layer false", "unlock", "maybeRecreate"
        )
    }

    @Test
    fun aDroppedSaveTargetCleansUpAndRunsTheDeferredRecreationLikeASave() {
        operations.saveTargetAsked("/cache/out.pdf", "out.pdf")
        operations.saveTargetCancelled()
        assertCalls("cleanupAfterSave", "maybeRecreate")
        assertNull(operations.pendingSavePath)
        assertNull(operations.pendingSaveName)
    }

    @Test
    fun theCancelButtonCancelsTheShownOperationAndShowsTheUpdateWindow() {
        operations.cancelPressed()
        assertCalls()
        assertFalse(operations.updateShown)
        operations.rotate(0)
        calls.clear()
        operations.cancelPressed()
        assertEquals("cancel 1", calls.first())
        assertTrue(operations.updateShown)
        assertFalse(operations.operationShown)
    }

    @Test
    fun incomingItemsAreTakenInTheirOrder() {
        assertFalse(operations.hasIncoming)
        operations.queueIncoming("first")
        operations.queueIncoming("second")
        assertTrue(operations.hasIncoming)
        assertEquals("first", operations.nextIncoming())
        assertEquals("second", operations.nextIncoming())
        assertNull(operations.nextIncoming())
    }

    @Test
    fun theOwnOperationWindowShowsTheOperationsPercentWithoutNotifying() {
        operations.rotate(0)
        assertEquals(MainTick.Wait, operations.tick(4_999, 0) { 30 })
        assertEquals(MainOperations.PROGRESS_INDETERMINATE, operations.operationWindow?.percent)
        assertEquals(MainTick.Draw(percent = MainOperations.PROGRESS_INDETERMINATE, notify = false), operations.tick(5_000, 0) { 30 })
        assertFalse(operations.percentShown)
        runner.progress(40)
        assertEquals(MainTick.Draw(percent = 40, notify = false), operations.tick(5_500, 0) { 30 })
        assertTrue(operations.percentShown)
        assertEquals(40, operations.operationWindow?.percent)
        runner.progress(null)
        assertEquals(MainTick.Draw(percent = MainOperations.PROGRESS_INDETERMINATE, notify = false), operations.tick(6_000, 0) { null })
        assertEquals(MainOperations.PROGRESS_INDETERMINATE, operations.operationWindow?.percent)
    }

    @Test
    fun everyShownWindowStartsWithoutPercentAndKeepsItsOwnText() {
        operations.rotate(0)
        val first = operations.operationWindow!!
        assertEquals("ROTATION", first.text)
        runner.progress(55)
        operations.tick(5_000, 0) { null }
        assertEquals(55, first.percent)
        finish(null)
        assertNull(operations.operationWindow)
        operations.delete(0)
        val second = operations.operationWindow!!
        assertNotSame(first, second)
        assertEquals("DELETE", second.text)
        assertEquals(MainOperations.PROGRESS_INDETERMINATE, second.percent)
        assertTrue(second.cancelEnabled)
    }

    @Test
    fun theUpdateWindowGetsThePercentOnlyWhileNoOperationWindowShows() {
        operations.rotate(0)
        operations.showUpdate("Restoring")
        val update = operations.updateWindow!!
        assertEquals("Restoring", update.text)
        runner.progress(20)
        assertEquals(MainTick.Draw(percent = 20, notify = false), operations.tick(5_000, 0) { 70 })
        assertEquals(20, operations.operationWindow?.percent)
        assertEquals(MainOperations.PROGRESS_INDETERMINATE, update.percent)
        operations.hideUpdate()
        operations.showUpdate(null)
        assertEquals("Updating", operations.updateWindow?.text)
    }

    @Test
    fun theCancelButtonWorksOnlyWhileItIsShownAndEnabled() {
        operations.disableCancel()
        operations.rotate(0)
        assertTrue(operations.operationWindow!!.cancelEnabled)
        operations.disableCancel()
        assertFalse(operations.operationWindow!!.cancelEnabled)
        calls.clear()
        operations.cancelPressed()
        assertCalls()
        assertTrue(operations.operationShown)
        finish(null)
        operations.rotate(1)
        assertTrue(operations.operationWindow!!.cancelEnabled)
        calls.clear()
        operations.cancelPressed()
        assertEquals("cancel 2", calls.first())
    }

    @Test
    fun theLayerShowsWhileADialogOrAProgressWindowIsOpen() {
        val dialogs = state.dialogs
        dialogs.open(MainScreenDialog.About)
        dialogs.close(MainDialog.ABOUT)
        assertLayers("layer true", "layer false")
        operations.rotate(0)
        finish(null)
        assertLayers("layer true", "layer false")
        dialogs.open(MainScreenDialog.About)
        operations.rotate(1)
        dialogs.close(MainDialog.ABOUT)
        finish(null)
        assertLayers("layer true", "layer true", "layer true", "layer false")
        operations.rotate(2)
        dialogs.open(MainScreenDialog.About)
        finish(null)
        dialogs.close(MainDialog.ABOUT)
        assertLayers("layer true", "layer true", "layer true", "layer false")
        operations.showUpdate(null)
        operations.hideUpdate()
        assertLayers("layer true", "layer false")
    }

    @Test
    fun theWindowStateChangesBeforeTheShellIsCalled() {
        work.windows = operations
        operations.rotate(0)
        finish(null)
        operations.showUpdate(null)
        operations.hideUpdate()
        assertEquals(
            listOf("layer true", "showOperation ROTATION/null/true", "hideWindows null/null/false", "layer false", "layer true", "hideUpdate null/null/false", "layer false"),
            calls.filter { it.startsWith("layer") || it.startsWith("show") || it.startsWith("hide") }
        )
    }

    @Test
    fun theUpdateWindowShowsTheScreensPercentAndNotifiesAtItsPace() {
        operations.showUpdate(null)
        assertEquals(MainTick.Draw(percent = 30, notify = true), operations.tick(6_000, 0) { 30 })
        assertEquals(30, operations.notified)
        assertEquals(MainTick.Draw(percent = 30, notify = false), operations.tick(6_500, 0) { 30 })
        assertEquals(MainTick.Draw(percent = 31, notify = false), operations.tick(6_900, 0) { 31 })
        assertEquals(MainTick.Draw(percent = 31, notify = true), operations.tick(7_000, 0) { 31 })
        operations.reloadStarted(ProgressMath.THUMBNAIL_PHASE_START)
        assertEquals(MainTick.Draw(percent = 90, notify = true), operations.tick(8_000, 0) { 31 })
        operations.thumbnailsCounted(95)
        assertEquals(MainTick.Draw(percent = 95, notify = true), operations.tick(9_000, 0) { 31 })
        operations.reloadReleased(ProgressMath.THUMBNAIL_PHASE_START)
        operations.reloadStarted(0)
        assertEquals(
            MainTick.Draw(percent = ProgressMath.screenPercent(50, ProgressMath.THUMBNAIL_PHASE_START)!!, notify = true),
            operations.tick(10_000, 0) { 50 }
        )
        operations.hideUpdate()
        assertEquals(MainTick.Stop, operations.tick(11_000, 0) { 50 })
    }

    @Test
    fun aHandedOverOperationNotifiesOnlyWhileTheRunnerStillHoldsIt() {
        list.select(0, checked = true)
        operations.rotate(0)
        finish(MainApplied(list.arrays, 5, fields.layout(), listOf(0), cleared = false, pageSizes = null))
        assertFalse(operations.notifies())
        runner.isHolding = true
        assertTrue(operations.notifies())
    }

    @Test
    fun theHandoverIsAbandonedOnlyWhenThereIsOne() {
        operations.abandonHandover()
        operations.rotate(0)
        finish(MainApplied(list.arrays, 5, fields.layout(), emptyList(), cleared = false, pageSizes = null))
        calls.clear()
        operations.abandonHandover()
        assertCalls("abandon 1")
    }

    private fun started(action: () -> Unit): MainStart {
        action()
        val start = work.started.last()
        finish(null)
        return start
    }

    private fun finish(applied: MainApplied?) {
        runner.finish(applied?.let(::FakeResult))
        operations.onState(runner.state.value)
    }

    private fun fail() {
        runner.fail(IllegalStateException("broken"))
        operations.onState(runner.state.value)
    }

    private fun assertChange(expected: MainChange, defaultPosition: Int, action: () -> Unit) {
        val start = started(action)
        assertEquals(expected, start.change)
        assertEquals(defaultPosition, start.defaultPosition)
    }

    private fun shownOrder(): List<Int> = (0 until list.count).map(list::group)

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls)

    private fun assertLayers(vararg expected: String) {
        assertEquals(expected.toList(), calls.filter { it.startsWith("layer") })
        calls.clear()
    }

    private fun assertReload(expected: MainReload) {
        val reload = work.reloads.last()
        assertEquals(expected.first, reload.first)
        assertEquals(expected.offset, reload.offset)
        assertEquals(expected.restorePrevious, reload.restorePrevious)
        assertEquals(expected.selected, reload.selected)
        assertEquals(expected.thumbnailsFrom, reload.thumbnailsFrom)
    }

    private fun assertRecord(live: MainScreenSaved.Spot, spot: List<Int>, selected: Set<Int>) {
        val record = state.startup.saved(live)
        assertEquals(spot, record.spot?.let { listOf(it.first, it.offset, it.rootScroll) })
        assertEquals(selected, record.selected)
    }

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override var hasWorkFile = true

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun dropFocus(field: MainField) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }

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
        var editor: CompletableDeferred<Unit>? = null

        override suspend fun loadEditor() {
            editor?.await()
        }

        override suspend fun read(profile: SettingsProfile): MainValues =
            MainSettings.readProfile(FakeStore(), profile, FileNameTemplates("First_[YYYY]", "Second_[YYYY]"))

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }

    private companion object {
        val CROP = PdfCropRect(0f, 0f, 1f, 0.5f)
    }
}
