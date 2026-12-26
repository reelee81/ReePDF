package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainBack
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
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
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenHoldTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val store = FakeStore()
    private val profiles = FakeProfiles(store)
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val signatureShell = FakeSignatureShell(calls)
    private val listShell = FakeListShell(calls)
    private val startupShell = FakeStartup(calls)
    private val state = MainScreenState(
        scope, FakeSettings(store), profiles, FakeShell(calls), runner, work, startupShell, MainOperationBackup(), FakeDialogShell(calls),
        signatureShell, FakeOwnShell(calls), listShell, FakeRenderer(calls), "3.35"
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
        signatureShell.files = listOf(MainSignatureFile(SIGNATURE, "sign_label.png"))
        signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
        signatureShell.starts = { operations.sign(it.starter, work::launch) }
        fields.enter(MainField.X, "20")
        fields.enter(MainField.Y, "30")
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aLiftNeedsAStartedFreeScreenAndAListThatIsNotBeingReplaced() {
        assertTrue(operations.mayLift())
        state.stopped()
        assertFalse(operations.mayLift())
        state.started()
        operations.showUpdate(null)
        assertFalse(operations.mayLift())
        operations.hideUpdate()
        operations.reload(MainReload(null, 0, restorePrevious = false, selected = null), null)
        assertFalse(operations.mayLift())
        work.releaseReload(MainListCells(4, null, null, 595f, 842f))
        settle()
        assertTrue(operations.mayLift())
        operations.dragStarted()
        assertFalse(operations.mayLift())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        assertTrue(operations.mayLift())
        operations.rotate(0)
        assertFalse(operations.mayLift())
    }

    @Test
    fun aSwitchTurnedWhileAPageIsHeldIsRefusedAndRebuildsNothingAfterTheReorderOfTheDrop() {
        list.select(0, checked = true)
        operations.dragStarted()
        list.dragMoved(0, 2)
        fields.onLandscape(true)
        assertFalse(fields.landscape)
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(2_000)
        assertStarted(PdfOperationKind.REORDER)
    }

    @Test
    fun aFingerDownOnAFreeScreenHoldsItUntilItLifts() {
        state.fingerDown()
        assertTrue(state.isHeld)
        operations.rotate(0)
        fields.loadProfile(SettingsProfile.ONE)
        fields.saveProfile(SettingsProfile.TWO)
        state.signatures.open()
        state.dialogs.openTimestamp()
        assertFalse(state.works.start(MainWorkKind.READING_FILE) { calls += "read" })
        assertTrue(work.started.isEmpty())
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse(operations.busy().takesIncoming)
        assertBack(MainBack.Ignore)
        state.fingerUp()
        assertFalse(state.isHeld)
        listShell.runLater()
        assertTrue(calls.isEmpty())
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        assertEquals(0, profiles.reads)
        assertBack(MainBack.Exit)
    }

    @Test
    fun aFingerOnAnOpenWindowHoldsSoTheBackButtonAndAWaitingResultWaitUntilItLifts() {
        state.dialogs.openTimestamp()
        state.fingerDown()
        assertBack(MainBack.Ignore)
        state.works.takeWaiting()
        state.works.receive(ChosenSettings("settings", saves = false))
        elapse(2_000)
        assertFalse("read load settings" in calls)
        state.fingerUp()
        elapse(RETRY_MS)
        assertTrue("read load settings" in calls)
        assertBack(MainBack.Close(MainDialog.TIMESTAMP))
    }

    @Test
    fun aFingerDownDuringAWorkOrAnOperationIsNoHoldSoTheWorkGoesOnToItsOwnWindow() {
        val reading = CompletableDeferred<Unit>()
        state.works.start(MainWorkKind.READING_FILE) { work ->
            reading.await()
            calls += "password ${work.askInputPassword("file.pdf", wrong = false)}"
        }
        state.fingerDown()
        assertFalse(state.isHeld)
        reading.complete(Unit)
        settle()
        assertEquals(listOf(MainDialog.PASSWORD), state.dialogs.shown.map { it.kind })
        (state.dialogs.shown.single() as MainScreenDialog.Password).enter("secret")
        state.dialogs.acceptPassword()
        settle()
        assertTrue("password secret" in calls)
        assertFalse(state.works.isWorking)
        state.fingerUp()
        operations.rotate(0)
        assertStarted(PdfOperationKind.ROTATION)
        calls.clear()
        state.fingerDown()
        assertFalse(state.isHeld)
        state.fingerUp()
        listShell.runLater()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun aPageLiftsUnderItsOwnFingerAndHoldsUntilTheReorderOfItsDrop() {
        state.fingerDown()
        assertTrue(operations.mayLift())
        operations.dragStarted()
        assertFalse(operations.mayLift())
        state.fingerUp()
        assertTrue(state.isHeld)
        list.dragMoved(0, 2)
        assertTrue(list.dragEnded())
        assertTrue(state.isHeld)
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
        assertFalse(state.isHeld)
    }

    @Test
    fun theScreenStoppingEndsTheFingerHold() {
        state.fingerDown()
        state.stopped()
        assertFalse(state.isHeld)
        state.started()
        operations.rotate(0)
        assertStarted(PdfOperationKind.ROTATION)
    }

    @Test
    fun theControlsAreRefusedWhileAFingerHoldsAndNothingRunsAfterItLifts() {
        state.fingerDown()
        assertInputRefused()
        state.fingerUp()
        assertNothingRunsAfterwards()
        assertInputTaken()
    }

    @Test
    fun theControlsAreRefusedWhileAPageIsHeldAndNothingRunsAfterTheDrop() {
        operations.dragStarted()
        assertInputRefused()
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        assertNothingRunsAfterwards()
        assertInputTaken()
    }

    @Test
    fun theControlsAreRefusedDuringAWorkAndNothingRunsAfterIt() {
        val reading = CompletableDeferred<Unit>()
        state.works.start(MainWorkKind.READING_FILE) { reading.await() }
        assertInputRefused()
        reading.complete(Unit)
        settle()
        assertNothingRunsAfterwards()
        assertInputTaken()
    }

    @Test
    fun theControlsAreRefusedWhileAnotherWindowIsOpenAndNothingRunsAfterItsAnswer() {
        assertTrue(state.away.open {})
        assertInputRefused()
        state.away.answered()
        assertNothingRunsAfterwards()
        assertInputTaken()
    }

    @Test
    fun nothingStartsOpensLiftsOrChangesWhileAnotherWindowIsOpen() {
        list.select(1, checked = true)
        openedChooser()
        state.away.open {}
        for (starter in MainStarter.entries) assertFalse("$starter", operations.canStart(starter))
        assertTrue(state.isHeld)
        assertFalse(operations.mayLift())
        assertFalse(operations.busy().takesIncoming)
        operations.rotate(0)
        operations.start(PdfOperationKind.PRINT, MainStarter.USER, work::launch)
        fields.saveProfile(SettingsProfile.ONE)
        fields.loadProfile(SettingsProfile.TWO)
        state.signatures.pickNew()
        state.signatures.place(0)
        state.signatures.accept()
        state.menu.open()
        state.dialogs.openTimestamp()
        list.toggle(0)
        list.toggleAll()
        assertNull(list.cropperStart(0))
        fields.onFocus(MainField.ROWS, true, pressed = true)
        assertBack(MainBack.Ignore)
        assertNothingRunsAfterwards()
        assertEquals(listOf("clearFocus ROWS"), calls)
        assertEquals(listOf(1), list.selectedSlots())
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        state.away.answered()
        assertTrue(operations.mayLift() || state.dialogs.shown.isNotEmpty())
        assertBack(MainBack.Close(MainDialog.SIGNATURE_CHOOSER))
    }

    @Test
    fun aFingerPutDownWhileAnotherWindowIsOpenHoldsNothingAfterItsAnswer() {
        state.away.open {}
        state.fingerDown()
        state.away.answered()
        assertFalse(state.isHeld)
        operations.rotate(0)
        assertStarted(PdfOperationKind.ROTATION)
    }

    @Test
    fun aResultStartsInTheStepOfTheAnswerBeforeAWaitingSharedFile() {
        val startup = state.startup
        startup.restore(null)
        work.releaseReload()
        elapse(2_000)
        state.away.open {}
        state.stopped()
        state.works.share("shared")
        elapse(5_000)
        assertFalse("read shared" in calls)
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        calls.clear()
        state.started()
        state.away.answered()
        startup.viewerArrived("edited")
        assertStarted(PdfOperationKind.VIEWER_EDIT)
        elapse(5_000)
        assertFalse("read shared" in calls)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(RETRY_MS)
        assertTrue("read shared" in calls)
    }

    @Test
    fun aFileSharedWhileAPageIsPreparedStaysBehindTheWindowThatOpensAtTheReturn() =
        assertWindowOfTheReturnComesFirst(sharedAtHome = true, newStart = false)

    @Test
    fun aFileSharedUnderAWindowThatOpenedAtTheReturnWaitsForItsAnswer() = assertWindowOfTheReturnComesFirst(sharedAtHome = false, newStart = false)

    @Test
    fun aNewStartOfTheAppWhileAWindowOpensIsNotTheEndOfThatWindow() = assertWindowOfTheReturnComesFirst(sharedAtHome = false, newStart = true)

    @Test
    fun aWindowThatClosesWithoutAnAnswerLetsTheScreenGoAtTheReturn() {
        for ((name, goesAway) in listOf("paused" to state::paused, "stopped" to state::stopped)) {
            state.away.open { startupShell.covered = true }
            goesAway()
            state.started()
            state.resumed()
            assertTrue(name, state.isHeld)

            startupShell.covered = false
            goesAway()
            state.started()
            state.resumed()
            assertFalse(name, state.isHeld)
        }
    }

    @Test
    fun aWindowTheSystemHidesFromTheAppHoldsTheScreenUntilItsAnswerAlsoAfterARecreation() {
        assertTrue(state.away.open {})
        startedAgain()
        leave()
        state.started()
        state.resumed()
        assertTrue(state.isHeld)
        val saved = state.startup.saved(null)
        assertEquals(listOf(true, false), listOf(saved.away, saved.awaySeen))

        state.away.answered()
        assertFalse(state.isHeld)
        state.away.open { startupShell.covered = true }
        assertEquals(listOf(true, true), state.startup.saved(null).let { listOf(it.away, it.awaySeen) })
    }

    @Test
    fun aRefusedFocusTakesTheShownTextSoItsDropStartsNothingEvenAfterTheTextChangedUnfocused() {
        fields.onFocus(MainField.ROWS, true)
        fields.onFocus(MainField.ROWS, false)
        fields.enter(MainField.ROWS, "3")
        state.fingerDown()
        fields.onFocus(MainField.ROWS, true)
        fields.onFocus(MainField.ROWS, false)
        state.fingerUp()
        assertNothingRunsAfterwards()
    }

    @Test
    fun theHoldingFingerKeepsTheFocusOfTheFieldItPressesAndItsEditRebuildsWhenTheFingerLifts() {
        state.fingerDown()
        fields.onFocus(MainField.ROWS, true, pressed = true)
        assertFalse("clearFocus ROWS" in calls)
        fields.enter(MainField.ROWS, "3")
        fields.onFocus(MainField.ROWS, false)
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        state.fingerUp()
        elapse(RETRY_MS)
        assertStarted(PdfOperationKind.LAYOUT)
        assertEquals(3, work.started.single().layout.rows)
    }

    @Test
    fun theHoldingFingerKeepsNoFocusOfAFieldItDoesNotPress() {
        state.fingerDown()
        fields.onFocus(MainField.ROWS, true, pressed = true)
        fields.onFocus(MainField.ROWS, false)
        fields.onFocus(MainField.COLUMNS, true)
        assertTrue("clearFocus COLUMNS" in calls)
        assertFalse("clearFocus ROWS" in calls)
        fields.onFocus(MainField.COLUMNS, false)
        state.fingerUp()
        assertNothingRunsAfterwards()
    }

    @Test
    fun aPressedFieldKeepsNoFocusWhileAPageIsHeldOrDuringAWork() {
        operations.dragStarted()
        fields.onFocus(MainField.ROWS, true, pressed = true)
        assertTrue("clearFocus ROWS" in calls)
        fields.onFocus(MainField.ROWS, false)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        val reading = CompletableDeferred<Unit>()
        assertTrue(state.works.start(MainWorkKind.READING_FILE) { reading.await() })
        calls.clear()
        fields.onFocus(MainField.ROWS, true, pressed = true)
        assertTrue("clearFocus ROWS" in calls)
        fields.onFocus(MainField.ROWS, false)
        reading.complete(Unit)
        settle()
        assertNothingRunsAfterwards()
    }

    @Test
    fun aFieldLeftAsTheFingerComesDownStillStartsItsRebuildAndTheFingerIsNoHold() {
        fields.onFocus(MainField.COLUMNS, true)
        fields.enter(MainField.COLUMNS, "2")
        fields.onFocus(MainField.COLUMNS, false)
        state.fingerDown()
        assertStarted(PdfOperationKind.LAYOUT)
        assertEquals(2, work.started.single().layout.cols)
        assertFalse(state.isHeld)
    }

    @Test
    fun theProfileButtonsDoNothingWhileAPageIsHeld() {
        operations.dragStarted()
        fields.loadProfile(SettingsProfile.ONE)
        fields.saveProfile(SettingsProfile.TWO)
        elapse(2_000)
        assertEquals(0, profiles.reads)
        assertFalse(state.works.isWorking)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(2_000)
        assertEquals(0, profiles.reads)
        assertFalse("tell ProfileSaved" in calls)
    }

    @Test
    fun aSignatureAcceptedAsTheScreenStopsSignsOnlyWhenItIsShownAgain() {
        list.select(1, checked = true)
        openedChooser()
        signatureShell.hold = CompletableDeferred()
        state.signatures.accept()
        settle()
        state.stopped()
        signatureShell.hold?.complete(Unit)
        settle()
        assertTrue(signatureShell.signed.isEmpty())
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        state.started()
        settle()
        assertStarted(PdfOperationKind.SIGN)
        assertTrue(state.dialogs.shown.isEmpty())
    }

    @Test
    fun theWindowButtonsDoNothingWhileAPageIsHeld() {
        operations.dragStarted()
        state.signatures.open()
        list.select(1, checked = true)
        state.signatures.open()
        state.dialogs.openTimestamp()
        state.dialogs.openPosition(list.selectedSlots(), fromMainWindow = true)
        state.dialogs.open(MainScreenDialog.ExitApp)
        state.dialogs.open(MainScreenDialog.About)
        scope.launch { calls += "answer ${state.dialogs.askOutputPassword(accepts = { true })}" }
        elapse(2_000)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertEquals(listOf("answer null"), calls)
    }

    @Test
    fun noPageLiftsWhileTheChooserIsListedAndTheChooserOpensRightAfterTheList() {
        list.select(1, checked = true)
        signatureShell.listing = CompletableDeferred()
        state.signatures.open()
        settle()
        assertEquals(MainWorkKind.MOMENTARY, state.works.current?.kind)
        assertFalse(operations.mayLift())
        signatureShell.listing?.complete(Unit)
        settle()
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        assertFalse(state.works.isWorking)
    }

    @Test
    fun theSignatureButtonDoesNothingDuringTheReorderOfADrop() {
        list.select(1, checked = true)
        operations.dragStarted()
        list.dragMoved(1, 3)
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
        state.signatures.open()
        elapse(2_000)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse("list" in calls)
    }

    @Test
    fun noDeleteStartsWhileTheChooserIsListed() {
        list.selectAll(checked = true)
        signatureShell.listing = CompletableDeferred()
        state.signatures.open()
        settle()
        operations.deleteSelected()
        assertTrue(work.started.isEmpty())
        signatureShell.listing?.complete(Unit)
        settle()
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        assertEquals(4, list.selectedCount)
    }

    @Test
    fun theSelectionDoesNotChangeWhileAPageIsHeldNorBeforeTheReorderOfItsDrop() {
        list.select(1, checked = true)
        operations.dragStarted()
        list.toggle(0)
        list.toggle(1)
        list.toggleAll()
        assertEquals(listOf(1), list.selectedSlots())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        list.toggle(0)
        assertEquals(listOf(0, 1), list.selectedSlots())
        operations.dragStarted()
        list.dragMoved(0, 3)
        assertTrue(list.dragEnded())
        list.toggle(1)
        list.toggleAll()
        assertEquals(listOf(0, 3), list.selectedSlots())
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
    }

    @Test
    fun theCropperDoesNotStartWhileAPageIsHeldNorBeforeTheReorderOfItsDrop() {
        assertNotNull(list.cropperStart(0))
        operations.dragStarted()
        assertNull(list.cropperStart(0))
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        assertNotNull(list.cropperStart(0))
        operations.dragStarted()
        list.dragMoved(0, 3)
        assertTrue(list.dragEnded())
        assertNull(list.cropperStart(1))
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
    }

    @Test
    fun aChooserComingBackFromTheImagePickerOrThePlacerOpensOnlyAfterTheDrop() {
        list.select(1, checked = true)
        operations.dragStarted()
        startupShell.reads = { copying, _ -> state.signatures.reopen(copying) }
        state.works.takeWaiting()
        state.works.receive(ChosenSignature(SIGNATURE, again = false))
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        state.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        operations.dragStarted()
        operations.startWhenFree(MainStarter.RESULT) { state.signatures.placerCancelled(SIGNATURE) }
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertEquals(0, (state.dialogs.shown.single() as MainScreenDialog.SignatureChooser).selected)
    }

    @Test
    fun aPageIsNotLiftedUnderAnOpenWindow() {
        state.dialogs.openTimestamp()
        assertFalse(operations.mayLift())
        state.dialogs.close(MainDialog.TIMESTAMP)
        assertTrue(operations.mayLift())
        scope.launch { state.dialogs.askOutputPassword(accepts = { true }) }
        settle()
        assertFalse(operations.mayLift())
        state.dialogs.close(MainDialog.PASSWORD)
        settle()
        assertTrue(operations.mayLift())
    }

    @Test
    fun aSaveTargetStartsAtOnceOnAFreeScreenAndAfterTheDropWhileAPageIsHeld() {
        operations.startWhenFree(MainStarter.RESULT) { calls += "write 1" }
        assertEquals(listOf("write 1"), calls)
        operations.dragStarted()
        operations.startWhenFree(MainStarter.RESULT) { calls += "write 2" }
        elapse(2_000)
        assertFalse("write 2" in calls)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertTrue("write 2" in calls)
    }

    @Test
    fun anIncomingFileQueuesBehindTheHeldPageAndTheProfileLoadWorkAndThenItsReadingWorkImports() {
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        operations.dragStarted()
        assertFalse(operations.busy().takesIncoming)
        assertFalse(state.works.start(MainWorkKind.READING_FILE) { calls += "read" })
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        fields.loadProfile(SettingsProfile.ONE)
        settle()
        assertEquals(MainWorkKind.PROFILE_LOAD, state.works.current?.kind)
        elapse(2_000)
        assertFalse(operations.busy().takesIncoming)
        assertFalse(state.works.start(MainWorkKind.READING_FILE) { calls += "read" })
        editor.complete(Unit)
        settle()
        assertNull(state.works.current)
        assertTrue(operations.busy().takesIncoming)
        assertTrue(
            state.works.start(MainWorkKind.READING_FILE) { reading ->
                reading.awaitStart(MainStarter.INCOMING)
                reading.proceed { calls += "import" }
            }
        )
        settle()
        assertFalse("read" in calls)
        assertTrue("import" in calls)
        assertNull(state.works.current)
    }

    private fun assertInputRefused() {
        val shown = switches()
        calls.clear()
        turnEverything()
        assertEquals(shown, switches())
        assertEquals(listOf("clearFocus ROWS"), calls)
    }

    private fun assertWindowOfTheReturnComesFirst(sharedAtHome: Boolean, newStart: Boolean) {
        state.startup.restore(null)
        work.releaseReload()
        elapse(2_000)
        work.delivers = { state.away.open { startupShell.covered = true } }
        startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
        operations.start(PdfOperationKind.OPEN, MainStarter.USER, work::launch)
        leave()
        runner.finish(FakeResult(null))
        if (sharedAtHome) state.works.share("shared")
        elapse(2_000)

        state.started()
        operations.onState(runner.state.value)
        state.resumed()
        if (newStart) startedAgain()
        assertTrue(state.away.isOpen)
        operations.rotate(0)
        elapse(5_000)
        leave()
        if (!sharedAtHome) state.works.share("shared")
        elapse(5_000)
        assertFalse("read shared" in calls)

        state.started()
        startupShell.covered = false
        state.away.answered()
        state.startup.viewerArrived("edited")
        assertStarted(PdfOperationKind.OPEN, PdfOperationKind.VIEWER_EDIT)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(RETRY_MS)
        assertTrue("read shared" in calls)
    }

    private fun leave() {
        state.paused()
        state.stopped()
    }

    private fun startedAgain() {
        state.paused()
        state.resumed()
    }

    private fun assertInputTaken() {
        val turned = turned()
        calls.clear()
        turnEverything()
        assertEquals(turned, switches())
        assertTrue("chooseFile" in calls)
        assertFalse("clearFocus ROWS" in calls)
        assertStarted(PdfOperationKind.LAYOUT)
    }

    private fun assertNothingRunsAfterwards() {
        elapse(2_000)
        listShell.runLater()
        elapse(2_000)
        assertTrue(work.started.isEmpty())
    }

    private fun turnEverything() {
        val turned = turned()
        fields.onLandscape(turned.landscape)
        fields.onFrame(turned.frame)
        fields.onScale(turned.scale)
        fields.onPassword(turned.password)
        fields.chooseFile()
        fields.onFocus(MainField.ROWS, true)
        fields.onFocus(MainField.ROWS, false)
    }

    private fun switches() = Switches(fields.landscape, fields.frame, fields.scale, fields.password)

    private fun turned() = Switches(!fields.landscape, !fields.frame, if (fields.scale == ScaleMode.FIT) ScaleMode.OFF else ScaleMode.FIT, !fields.password)

    private fun assertBack(expected: MainBack) = assertEquals(
        expected,
        MainOperations.back(state.dialogs.reachable.asReversed().map { it.kind }, operations.progressShown, state.works.isWorking, state.isHeld, selected = false)
    )

    private fun openedChooser() {
        state.signatures.open()
        settle()
        state.signatures.selectSignature(0)
        calls.clear()
    }

    private fun settle() = scheduler.runCurrent()

    private fun elapse(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }

    private fun assertStarted(vararg expected: PdfOperationKind) = assertEquals(expected.toList(), work.started.map { it.kind })

    private data class Switches(val landscape: Boolean, val frame: Boolean, val scale: ScaleMode, val password: Boolean)

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = TEMPLATES
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) {
            calls += "clearFocus ${fields.joinToString()}"
        }

        override fun chooseFile() {
            calls += "chooseFile"
        }

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }
    }

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, SettingsValue>()

        override fun text(key: String): String? = (values[key] as? SettingsValue.Text)?.text

        override fun number(key: String): Int? = (values[key] as? SettingsValue.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? SettingsValue.Flag)?.flag

        override fun write(values: Map<String, SettingsValue>) {
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles(private val store: SettingsStore) : MainScreenProfiles {
        var editor: CompletableDeferred<Unit>? = null
        var reads = 0

        override suspend fun loadEditor() {
            editor?.await()
        }

        override suspend fun read(profile: SettingsProfile): MainValues {
            reads++
            return MainSettings.readProfile(store, profile, TEMPLATES)
        }

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val RETRY_MS = 500L
        const val SIGNATURE = "/files/Signatures/sign_label.png"
        val TEMPLATES = FileNameTemplates("Label_1_", "Label_2_")
    }
}
