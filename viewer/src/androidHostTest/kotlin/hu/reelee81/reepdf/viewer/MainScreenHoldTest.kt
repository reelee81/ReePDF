package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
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
    private val state = MainScreenState(
        scope, FakeSettings(store), profiles, FakeShell(calls), runner, work, FakeStartup(calls), MainOperationBackup(), FakeDialogShell(calls),
        signatureShell, FakeListShell(calls), FakeRenderer(calls), "3.35"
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
        fields.onText(MainField.X, "20")
        fields.onText(MainField.Y, "30")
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
    fun aSwitchTurnedWhileAPageIsHeldRebuildsOnlyAfterTheReorderOfTheDrop() {
        list.select(0, checked = true)
        operations.dragStarted()
        list.dragMoved(0, 2)
        fields.onLandscape(true)
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
        elapse(2_000)
        assertStarted(PdfOperationKind.REORDER)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(RETRY_MS)
        assertStarted(PdfOperationKind.REORDER, PdfOperationKind.LAYOUT)
        assertTrue(work.started.last().layout.isLandscape)
    }

    @Test
    fun aProfileLoadedWhileAPageIsHeldReadsNothingUntilTheDrop() {
        operations.dragStarted()
        fields.loadProfile(SettingsProfile.ONE)
        elapse(2_000)
        assertEquals(0, profiles.reads)
        assertTrue(fields.isProfileBusy)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertEquals(1, profiles.reads)
        assertFalse(fields.isProfileBusy)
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
        scope.launch { calls += "answer ${state.dialogs.askOutputPassword()}" }
        elapse(2_000)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertEquals(listOf("answer null", "maybeRecreate"), calls)
    }

    @Test
    fun aChooserAskedForJustBeforeTheLiftOpensAfterTheDrop() {
        list.select(1, checked = true)
        signatureShell.listing = CompletableDeferred()
        state.signatures.open()
        settle()
        operations.dragStarted()
        signatureShell.listing?.complete(Unit)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
    }

    @Test
    fun aChooserAskedForJustBeforeTheLiftOpensOnlyAfterTheReorderOfTheDrop() {
        list.select(1, checked = true)
        signatureShell.listing = CompletableDeferred()
        state.signatures.open()
        settle()
        operations.dragStarted()
        list.dragMoved(1, 3)
        signatureShell.listing?.complete(Unit)
        assertTrue(list.dragEnded())
        operations.dropped(changed = true)
        assertStarted(PdfOperationKind.REORDER)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(RETRY_MS)
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
    }

    @Test
    fun aChooserThatWaitedForADeleteTellsToSelectAPageWhenNoneIsLeft() {
        list.selectAll(checked = true)
        signatureShell.listing = CompletableDeferred()
        state.signatures.open()
        settle()
        operations.deleteSelected()
        assertStarted(PdfOperationKind.DELETE_SELECTED)
        signatureShell.listing?.complete(Unit)
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        runner.finish(FakeResult(MainApplied(PageArrays(IntArray(0), IntArray(0), emptyMap()), 5, null, emptyList(), cleared = true, pageSizes = null)))
        operations.onState(runner.state.value)
        elapse(RETRY_MS)
        assertEquals(0, list.selectedCount)
        assertTrue(state.dialogs.shown.isEmpty())
        assertTrue("tell SelectAPage" in calls)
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
        state.signatures.reopen()
        elapse(2_000)
        assertTrue(state.dialogs.shown.isEmpty())
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        elapse(RETRY_MS)
        assertEquals(listOf(MainDialog.SIGNATURE_CHOOSER), state.dialogs.shown.map { it.kind })
        state.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
        signatureShell.listing = CompletableDeferred()
        state.signatures.placerCancelled(SIGNATURE)
        settle()
        operations.dragStarted()
        signatureShell.listing?.complete(Unit)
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
        scope.launch { state.dialogs.askOutputPassword() }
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
    fun anIncomingFileWaitsForTheHeldPageAndForTheProfileLoad() {
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        operations.dragStarted()
        scope.launch {
            operations.awaitStart(MainStarter.INCOMING)
            calls += "import"
        }
        elapse(2_000)
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        fields.loadProfile(SettingsProfile.ONE)
        settle()
        assertTrue(fields.isProfileBusy)
        elapse(2_000)
        assertFalse("import" in calls)
        editor.complete(Unit)
        elapse(RETRY_MS)
        assertTrue("import" in calls)
    }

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

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = TEMPLATES
        override val hasWorkFile = true

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun tell(message: MainScreenMessage) {
            calls += "tell $message"
        }

        override fun showButtons() = Unit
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

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }

    private companion object {
        const val RETRY_MS = 500L
        const val SIGNATURE = "/files/Signatures/sign_label.png"
        val TEMPLATES = FileNameTemplates("Label_1_", "Label_2_")
    }
}
