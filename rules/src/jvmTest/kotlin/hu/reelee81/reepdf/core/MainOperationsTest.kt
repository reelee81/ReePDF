package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainOperationsTest {
    @Test
    fun everyKindKeepsTheExistingOutputAndSourceRewriteFlags() {
        val outputs = setOf(
            PdfOperationKind.PRINT,
            PdfOperationKind.SEND,
            PdfOperationKind.OPEN,
            PdfOperationKind.SAVE_EXPORT,
            PdfOperationKind.SAVE_WRITE
        )
        val rewrites = setOf(
            PdfOperationKind.DELETE_GROUP,
            PdfOperationKind.DELETE_SELECTED,
            PdfOperationKind.EMPTY_PAGE,
            PdfOperationKind.REORDER,
            PdfOperationKind.SIGN
        )
        for (kind in KINDS) {
            assertFlag(kind in outputs, kind, MainOperations::isOutput)
            assertFlag(kind in rewrites, kind, MainOperations::rewritesSource)
        }
    }

    @Test
    fun everyKindKeepsTheExistingFailureMessage() {
        val expected = mapOf(
            PdfOperationKind.CROP to MainFailure.CROP,
            PdfOperationKind.ROTATION to MainFailure.ROTATION,
            PdfOperationKind.POSITION to MainFailure.POSITION,
            PdfOperationKind.LAYOUT to MainFailure.LAYOUT,
            PdfOperationKind.DELETE_GROUP to MainFailure.DELETE_GROUP,
            PdfOperationKind.DELETE_SELECTED to MainFailure.DELETE_SELECTED,
            PdfOperationKind.EMPTY_PAGE to MainFailure.EMPTY_PAGE,
            PdfOperationKind.REORDER to MainFailure.REORDER,
            PdfOperationKind.IMPORT to MainFailure.IMPORT,
            PdfOperationKind.VIEWER_EDIT to MainFailure.VIEWER_EDIT,
            PdfOperationKind.SIGN to MainFailure.SIGN,
            PdfOperationKind.PRINT to MainFailure.GENERATE,
            PdfOperationKind.SEND to MainFailure.SHARE,
            PdfOperationKind.OPEN to MainFailure.OPEN,
            PdfOperationKind.SAVE_EXPORT to MainFailure.GENERATE,
            PdfOperationKind.SAVE_WRITE to MainFailure.GENERATE,
            null to MainFailure.CROP
        )
        assertEquals(KINDS.toSet(), expected.keys)
        for ((kind, failure) in expected) assertFailure(failure, kind)
    }

    @Test
    fun everyKindKeepsTheExistingProgressText() {
        val expected = mapOf(
            PdfOperationKind.CROP to MainProgressText.CROP,
            PdfOperationKind.ROTATION to MainProgressText.ROTATION,
            PdfOperationKind.POSITION to MainProgressText.POSITION,
            PdfOperationKind.LAYOUT to MainProgressText.PAGE_LAYOUT,
            PdfOperationKind.DELETE_GROUP to MainProgressText.DELETE,
            PdfOperationKind.DELETE_SELECTED to MainProgressText.DELETE,
            PdfOperationKind.EMPTY_PAGE to MainProgressText.EMPTY_PAGE,
            PdfOperationKind.REORDER to MainProgressText.REORDER,
            PdfOperationKind.IMPORT to MainProgressText.OPENING,
            PdfOperationKind.VIEWER_EDIT to MainProgressText.PAGE_LAYOUT,
            PdfOperationKind.SIGN to MainProgressText.SIGNING,
            PdfOperationKind.PRINT to MainProgressText.PRINT,
            PdfOperationKind.SEND to MainProgressText.SHARE,
            PdfOperationKind.OPEN to MainProgressText.PDF_READING,
            PdfOperationKind.SAVE_EXPORT to MainProgressText.SAVE,
            PdfOperationKind.SAVE_WRITE to MainProgressText.SAVE
        )
        assertEquals(PdfOperationKind.entries.toSet(), expected.keys)
        for ((kind, text) in expected) assertEquals("$kind", text, MainOperations.progressText(kind))
    }

    @Test
    fun anOperationStartsOnlyOnAFreeScreenWithoutAHeldControlOrAWork() {
        for ((flags, busy) in allBusy()) {
            val free = busy.operation is PdfOperationState.Idle && !flags[2] && !flags[6]
            val held = flags[4]
            val working = flags[5]
            assertEquals(free && !held && !working, busy.startsOperation(releasesHold = false, continuesWork = false))
            assertEquals(free && !working, busy.startsOperation(releasesHold = true, continuesWork = false))
            assertEquals(free && !held, busy.startsOperation(releasesHold = false, continuesWork = true))
        }
    }

    @Test
    fun aWorkStartsOnlyOnAFreeScreenWithoutAHeldControlOrAnotherWork() {
        for ((flags, busy) in allBusy()) {
            assertEquals(busy.operation is PdfOperationState.Idle && !flags[2] && !flags[4] && !flags[5] && !flags[6], busy.startsWork)
        }
    }

    @Test
    fun aFingerHoldsOnlyWhenItComesDownOnAFreeScreenWithoutAWork() {
        for ((flags, busy) in allBusy()) {
            assertEquals(busy.operation is PdfOperationState.Idle && !flags[2] && !flags[5] && !flags[6], busy.holdsFinger)
        }
    }

    @Test
    fun theSelectionIsDroppedOnlyAfterDeletingTheSelectedAndSigning() {
        for (kind in KINDS) {
            val dropped = kind == PdfOperationKind.DELETE_SELECTED || kind == PdfOperationKind.SIGN
            assertFlag(!dropped, kind, MainOperations::keepsSelection)
        }
    }

    @Test
    fun onlyAnEmptyPageWithoutResultAsksToSelectAPage() {
        for (kind in KINDS) assertFlag(kind == PdfOperationKind.EMPTY_PAGE, kind, MainOperations::asksForPageWhenEmpty)
    }

    @Test
    fun aFinishedOutputEndsAsOutputWhateverItReturned() {
        for (kind in KINDS.filter(MainOperations::isOutput)) {
            for (changed in BOOLEANS) {
                for (cleared in BOOLEANS) assertEnding(MainEnding.OUTPUT, FINISH, kind, changed, cleared)
            }
        }
    }

    @Test
    fun aFinishedLayoutChangeEndsByItsResult() {
        for (kind in KINDS.filterNot(MainOperations::isOutput)) {
            assertEnding(MainEnding.EMPTY, FINISH, kind, changed = false, cleared = false)
            assertEnding(MainEnding.EMPTY, FINISH, kind, changed = false, cleared = true)
            assertEnding(MainEnding.CLEARED, FINISH, kind, changed = true, cleared = true)
            assertEnding(MainEnding.APPLIED, FINISH, kind, changed = true, cleared = false)
        }
    }

    @Test
    fun aFailureRestoresOnlyWhenTheKindRewroteTheSource() {
        for (kind in KINDS) {
            val expected = if (MainOperations.rewritesSource(kind)) MainEnding.FAILED_RESTORE else MainEnding.FAILED
            for (changed in BOOLEANS) assertEnding(expected, FAIL, kind, changed, cleared = false)
        }
    }

    @Test
    fun aCancelRestoresAndADiscardDiscardsForEveryKind() {
        for (kind in KINDS) {
            assertEnding(MainEnding.RESTORE, RESTORE, kind, changed = false, cleared = false)
            assertEnding(MainEnding.DISCARDED, DISCARDED, kind, changed = true, cleared = true)
        }
    }

    @Test
    fun onlyAnAppliedChangeAndACancelHandTheEndOverToTheReload() {
        val handing = MainEnding.entries.filter { it.handsOver }
        assertEquals(listOf(MainEnding.APPLIED, MainEnding.RESTORE), handing)
    }

    @Test
    fun theBackButtonDoesNothingWhileAProgressWindowShows() {
        for (open in allDialogSets()) {
            assertBack(MainBack.Ignore, open, progressShown = true, working = false, held = false)
            assertBack(MainBack.Ignore, open, progressShown = true, working = true, held = false)
        }
    }

    @Test
    fun theBackButtonDoesNothingWhileAControlIsHeld() {
        for (open in allDialogSets()) {
            for (order in listOf(open, open.reversed())) {
                assertBack(MainBack.Ignore, order, progressShown = false, working = false, held = true)
                assertBack(MainBack.Ignore, order, progressShown = false, working = true, held = true)
                assertBack(MainBack.Ignore, order, progressShown = true, working = false, held = true)
            }
        }
    }

    @Test
    fun theBackButtonClosesTheTopmostOpenDialog() {
        for (open in allDialogSets()) {
            for (order in listOf(open, open.reversed())) {
                val expected = order.firstOrNull()?.let(MainBack::Close) ?: MainBack.Exit
                assertBack(expected, order, progressShown = false, working = false, held = false)
            }
        }
    }

    @Test
    fun duringAWorkTheBackButtonClosesTheTopmostOpenDialogAndOtherwiseDoesNothing() {
        for (open in allDialogSets()) {
            for (order in listOf(open, open.reversed())) {
                val expected = order.firstOrNull()?.let(MainBack::Close) ?: MainBack.Ignore
                assertBack(expected, order, progressShown = false, working = true, held = false)
            }
        }
    }

    @Test
    fun theCoordinateWarningOpenedOverTheChooserClosesFirst() {
        assertBack(
            MainBack.Close(MainDialog.MAX_COORDINATES),
            listOf(MainDialog.MAX_COORDINATES, MainDialog.SIGNATURE_CHOOSER),
            progressShown = false,
            working = false,
            held = false
        )
    }

    @Test
    fun theExitAsksWhenPagesAreShownOrReloading() {
        assertExitAsks(false, pages = 0, reloading = false)
        assertExitAsks(true, pages = 0, reloading = true)
        assertExitAsks(true, pages = 1, reloading = false)
        assertExitAsks(true, pages = 30_000, reloading = true)
    }

    @Test
    fun theIncomingAndTheFreeRulesKeepTheExistingFormulasAndAWorkOrAnotherWindowQueuesTheIncoming() {
        for ((flags, busy) in allBusy()) {
            val state = busy.operation
            val busyForIncoming = flags[0] || flags[1] || flags[3] || flags[4] || flags[5] || flags[6] || PdfOperationScreen.isPending(state)
            assertEquals(!busyForIncoming, busy.takesIncoming)
            assertEquals(state is PdfOperationState.Idle && !flags[2] && !flags[6], busy.isFree)
        }
    }

    @Test
    fun anOwnedOperationWindowShowsTheOperationsPercent() {
        assertPercent(42, operationOwned = true, operation = 42, thumbnails = 95, tracker = 30, share = 90)
        assertPercent(null, operationOwned = true, operation = null, thumbnails = 95, tracker = 30, share = 90)
    }

    @Test
    fun theUpdateWindowShowsTheThumbnailsThenThePageSizes() {
        assertPercent(95, operationOwned = false, operation = 42, thumbnails = 95, tracker = 30, share = 90)
        assertPercent(27, operationOwned = false, operation = 42, thumbnails = null, tracker = 30, share = 90)
        assertPercent(30, operationOwned = false, operation = 42, thumbnails = null, tracker = 30, share = null)
        assertPercent(null, operationOwned = false, operation = 42, thumbnails = null, tracker = 100, share = null)
        assertPercent(null, operationOwned = false, operation = null, thumbnails = null, tracker = null, share = 90)
    }

    @Test
    fun theTrackerIsAskedOnlyWhenNeitherTheOperationNorTheThumbnailsGiveThePercent() {
        assertTrackerAsked(false, operationOwned = true, thumbnails = null)
        assertTrackerAsked(false, operationOwned = false, thumbnails = 95)
        assertTrackerAsked(true, operationOwned = false, thumbnails = null)
    }

    @Test
    fun theScreenNotifiesOnlyItsOwnProgressWhileNotHandedOverOrStillHolding() {
        assertNotifies(true, operationOwned = false, handedOver = false, holding = false)
        assertNotifies(true, operationOwned = false, handedOver = false, holding = true)
        assertNotifies(false, operationOwned = false, handedOver = true, holding = false)
        assertNotifies(true, operationOwned = false, handedOver = true, holding = true)
        assertNotifies(false, operationOwned = true, handedOver = false, holding = true)
        assertNotifies(false, operationOwned = true, handedOver = true, holding = true)
    }

    private fun assertFlag(expected: Boolean, kind: PdfOperationKind?, rule: (PdfOperationKind?) -> Boolean) {
        assertEquals("$kind", expected, rule(kind))
    }

    private fun assertFailure(expected: MainFailure, kind: PdfOperationKind?) {
        assertEquals("$kind", expected, MainOperations.failure(kind))
    }

    private fun assertEnding(
        expected: MainEnding,
        step: PdfOperationScreen.Step.Ended,
        kind: PdfOperationKind?,
        changed: Boolean,
        cleared: Boolean
    ) {
        assertEquals("$step $kind changed=$changed cleared=$cleared", expected, MainOperations.ending(step, kind, changed, cleared))
    }

    @Test
    fun theBackButtonFirstTakesTheSelectionOfTheFieldAway() {
        for (open in listOf(emptyList(), listOf(MainDialog.PASSWORD), listOf(MainDialog.IMPORT_WARNINGS))) {
            assertBack(MainBack.Deselect, open, progressShown = false, working = false, held = false, selected = true)
            assertBack(MainBack.Deselect, open, progressShown = false, working = true, held = false, selected = true)
            assertBack(MainBack.Deselect, open, progressShown = false, working = false, held = true, selected = true)
            assertBack(MainBack.Deselect, open, progressShown = true, working = false, held = false, selected = true)
        }
    }

    private fun assertBack(
        expected: MainBack,
        openTopFirst: List<MainDialog>,
        progressShown: Boolean,
        working: Boolean,
        held: Boolean,
        selected: Boolean = false
    ) {
        assertEquals("$openTopFirst", expected, MainOperations.back(openTopFirst, progressShown, working, held, selected))
    }

    private fun assertExitAsks(expected: Boolean, pages: Int, reloading: Boolean) {
        if (expected) assertTrue(MainOperations.asksBeforeExit(pages, reloading))
        else assertFalse(MainOperations.asksBeforeExit(pages, reloading))
    }

    private fun assertPercent(expected: Int?, operationOwned: Boolean, operation: Int?, thumbnails: Int?, tracker: Int?, share: Int?) {
        assertEquals(expected, MainOperations.progressPercent(operationOwned, operation, thumbnails, { tracker }, share))
    }

    private fun assertTrackerAsked(expected: Boolean, operationOwned: Boolean, thumbnails: Int?) {
        var asked = false
        MainOperations.progressPercent(operationOwned, 42, thumbnails, { asked = true; 30 }, 90)
        assertEquals(expected, asked)
    }

    private fun assertNotifies(expected: Boolean, operationOwned: Boolean, handedOver: Boolean, holding: Boolean) {
        assertEquals(expected, MainOperations.notifiesScreenProgress(operationOwned, handedOver, holding))
    }

    private fun allBusy(): List<Pair<BooleanArray, MainBusy>> = STATES.flatMap { state ->
        (0 until 128).map { bits ->
            val flags = BooleanArray(7) { (bits shr it) and 1 == 1 }
            flags to MainBusy(
                operationShown = flags[0],
                updateShown = flags[1],
                blocked = flags[2],
                reloading = flags[3],
                held = flags[4],
                working = flags[5],
                away = flags[6],
                operation = state
            )
        }
    }

    private fun allDialogSets(): List<List<MainDialog>> {
        val dialogs = MainDialog.entries
        return (0 until (1 shl dialogs.size)).map { bits -> dialogs.filterIndexed { i, _ -> (bits shr i) and 1 == 1 } }
    }

    private companion object {
        val KINDS: List<PdfOperationKind?> = PdfOperationKind.entries + listOf(null)
        val BOOLEANS = listOf(false, true)
        val REQUEST = PdfOperationRequest(7L, PdfOperationKind.LAYOUT, "Page layout")
        val FINISH = PdfOperationScreen.Step.Finish(7L, null)
        val FAIL = PdfOperationScreen.Step.Fail(7L, IllegalStateException("broken"))
        val RESTORE = PdfOperationScreen.Step.Restore(7L)
        val DISCARDED = PdfOperationScreen.Step.Discarded(7L)
        val STATES = listOf(
            PdfOperationState.Idle,
            PdfOperationState.Running(REQUEST, 40),
            PdfOperationState.Cancelling(REQUEST),
            PdfOperationState.Done(REQUEST),
            PdfOperationState.Cancelled(REQUEST),
            PdfOperationState.Failed(REQUEST, IllegalStateException("broken"))
        )
    }
}
