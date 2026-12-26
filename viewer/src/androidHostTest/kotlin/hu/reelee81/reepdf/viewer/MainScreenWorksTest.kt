package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainBack
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.coroutines.cancellation.CancellationException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenWorksTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val listShell = FakeListShell(calls)
    private val startupShell = FakeStartup(calls)
    private val state = MainScreenState(
        scope, FakeSettings(FakeStore()), FakeProfiles(), FakeShell(calls), runner, work, startupShell, MainOperationBackup(),
        FakeDialogShell(calls), FakeSignatureShell(calls), FakeOwnShell(calls), listShell, FakeRenderer(calls), "3.35"
    )
    private val operations = state.operations
    private val list = state.list
    private val works = state.works
    private val dialogs = state.dialogs

    init {
        state.fields.loadCurrent()
        state.started()
        state.resumed()
        list.loaded(MainListCells(4, null, null, 595f, 842f))
        list.applied(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()), 5, state.fields.layout())
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aWorkStartsOnlyOnAFreeScreenAlsoWhenTheScreenIsStopped() {
        val gate = CompletableDeferred<Unit>()
        assertTrue(works.start(MainWorkKind.MOMENTARY) { gate.await() })
        assertFalse(works.start(MainWorkKind.PROFILE_LOAD) { calls += "second" })
        gate.complete(Unit)
        settle()
        assertNull(works.current)
        operations.dragStarted()
        assertFalse(works.start(MainWorkKind.PROFILE_SAVE) { calls += "held" })
        assertFalse(list.dragEnded())
        operations.dropped(changed = false)
        operations.showUpdate(null)
        assertFalse(works.start(MainWorkKind.PROFILE_SAVE) { calls += "update" })
        operations.hideUpdate()
        operations.rotate(0)
        assertStarted(PdfOperationKind.ROTATION)
        assertFalse(works.start(MainWorkKind.PROFILE_SAVE) { calls += "operation" })
        runner.finish(null)
        assertFalse(works.start(MainWorkKind.PROFILE_SAVE) { calls += "pending" })
        operations.onState(runner.state.value)
        state.stopped()
        assertTrue(works.start(MainWorkKind.READING_FILE) { calls += "stopped" })
        assertEquals(listOf("stopped"), calls.filter { it in WORK_CALLS })
        state.destroyed(finishing = true, newest = true)
        assertFalse(works.start(MainWorkKind.READING_FILE) { calls += "ended" })
    }

    @Test
    fun aWorkShutsOutEveryStartLiftWindowResultAndIncomingFile() {
        list.select(1, checked = true)
        val gate = CompletableDeferred<Unit>()
        works.start(MainWorkKind.PROFILE_LOAD) { gate.await() }
        for (starter in MainStarter.entries) assertFalse("$starter", operations.canStart(starter))
        assertFalse(operations.mayLift())
        assertFalse(operations.busy().takesIncoming)
        assertFalse(dialogs.mayOpen)
        operations.rotate(0)
        operations.emptyPage()
        dialogs.openTimestamp()
        dialogs.openPosition(listOf(1), fromMainWindow = true)
        dialogs.open(MainScreenDialog.ExitApp)
        state.signatures.open()
        operations.startWhenFree(MainStarter.RESULT) { calls += "result" }
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        assertTrue(dialogs.shown.isEmpty())
        assertFalse("result" in calls)
        gate.complete(Unit)
        elapse(RETRY_MS)
        assertTrue("result" in calls)
        for (starter in MainStarter.entries) assertTrue("$starter", operations.canStart(starter))
        assertTrue(operations.mayLift())
        assertTrue(operations.busy().takesIncoming)
        assertTrue(dialogs.mayOpen)
    }

    @Test
    fun onlyTheWorksOwnContinuationPassesAndItsOperationWindowTakesOverInTheSameStep() {
        val gate = CompletableDeferred<Unit>()
        works.start(MainWorkKind.MOMENTARY) { work ->
            gate.await()
            work.proceed { operations.rotate(0) }
        }
        operations.rotate(1)
        assertTrue(work.started.isEmpty())
        calls.clear()
        gate.complete(Unit)
        settle()
        assertStarted(PdfOperationKind.ROTATION)
        assertEquals(MainChange.Rotate(listOf(0)), work.started.single().change)
        assertNull(works.current)
        assertTrue(operations.operationShown)
        assertTrue(state.layerShown)
        assertEquals(
            listOf("acceptProgress", "resetProgress", "showOperation", "lock", "render cancelAll", "launch ROTATION", "start 1"),
            calls
        )
    }

    @Test
    fun aContinuationIsRefusedOnceTheWorkIsOver() {
        var finished: MainWork? = null
        works.start(MainWorkKind.MOMENTARY) { finished = it }
        assertNull(works.current)
        val ended = finished ?: error("no work")
        assertFalse(ended.proceed { operations.rotate(0) })
        assertFalse(ended.proceed { dialogs.openTimestamp() })
        assertTrue(work.started.isEmpty())
        assertTrue(dialogs.shown.isEmpty())
    }

    @Test
    fun aWorkGoesOnInTheBackgroundAndStaysBusyUntilItsContinuationCanStartOnTheShownScreen() {
        state.stopped()
        works.start(MainWorkKind.READING_FILE) { work ->
            work.awaitStart(MainStarter.INCOMING)
            work.proceed { operations.rotate(0) }
        }
        elapse(2_000)
        assertTrue(work.started.isEmpty())
        assertTrue(works.isWorking)
        assertFalse(operations.busy().takesIncoming)
        state.started()
        elapse(RETRY_MS)
        assertStarted(PdfOperationKind.ROTATION)
        assertNull(works.current)
    }

    @Test
    fun aWorkWaitingForItsContinuationEndsWhenItIsCancelled() {
        state.stopped()
        works.start(MainWorkKind.READING_FILE) { work ->
            work.awaitStart(MainStarter.INCOMING)
            work.proceed { operations.rotate(0) }
        }
        elapse(2_000)
        works.cancelPressed()
        assertNull(works.current)
        state.started()
        elapse(2_000)
        assertTrue(work.started.isEmpty())
    }

    @Test
    fun theWindowShows300MsAfterTheStartOrAfterTheWorksOwnWindowClosedAndNeverOverIt() {
        val question = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        works.start(MainWorkKind.READING_FILE) { work ->
            question.await()
            work.proceed { dialogs.open(MainScreenDialog.MaxCoordinates(12, 34, imageTooLarge = false)) }
            answer.await()
        }
        assertFalse(works.windowShown)
        listShell.advance(299)
        assertFalse(works.windowShown)
        listShell.advance(1)
        assertTrue(works.windowShown)
        question.complete(Unit)
        settle()
        val asked = dialogs.shown.single()
        assertTrue(dialogs.isOwn(asked))
        assertFalse(works.windowShown)
        listShell.advance(1_000)
        assertFalse(works.windowShown)
        dialogs.close(MainDialog.MAX_COORDINATES)
        assertFalse(works.windowShown)
        listShell.advance(299)
        assertFalse(works.windowShown)
        listShell.advance(1)
        assertTrue(works.windowShown)
        answer.complete(Unit)
        settle()
        assertFalse(works.windowShown)
        assertFalse(dialogs.isOwn(asked))
    }

    @Test
    fun aWrongPasswordAskedAgainSoonShowsNoWindowBetweenTheTwoQuestions() {
        val probe = CompletableDeferred<Unit>()
        works.start(MainWorkKind.READING_FILE) { work ->
            work.askInputPassword("locked.pdf", wrong = false)
            probe.await()
            work.askInputPassword("locked.pdf", wrong = true)
        }
        settle()
        listShell.advance(1_000)
        val first = dialogs.shown.single() as MainScreenDialog.Password
        first.enter("abc")
        dialogs.acceptPassword()
        settle()
        assertTrue(dialogs.shown.isEmpty())
        assertFalse(works.windowShown)
        listShell.advance(299)
        assertFalse(works.windowShown)
        probe.complete(Unit)
        settle()
        val again = dialogs.shown.single() as MainScreenDialog.Password
        assertEquals(MainPasswordError.WRONG, again.error)
        listShell.advance(1_000)
        assertFalse(works.windowShown)
    }

    @Test
    fun aWindowOpenedBeforeTheWorkStaysBelowTheWorksWindowOutOfReachOfTheBackButton() {
        dialogs.openTimestamp()
        val timestamp = dialogs.shown.single()
        assertEquals(listOf(timestamp), dialogs.reachable)
        assertBack(MainBack.Close(MainDialog.TIMESTAMP))
        val gate = CompletableDeferred<Unit>()
        works.start(MainWorkKind.READING_FILE) { gate.await() }
        assertFalse(dialogs.isOwn(timestamp))
        assertTrue(dialogs.reachable.isEmpty())
        assertBack(MainBack.Ignore)
        listShell.advance(299)
        assertFalse(works.windowShown)
        listShell.advance(1)
        assertTrue(works.windowShown)
        assertBack(MainBack.Ignore)
        works.cancelPressed()
        assertFalse(works.windowShown)
        assertEquals(listOf(timestamp), dialogs.shown)
        assertEquals(listOf(timestamp), dialogs.reachable)
        assertBack(MainBack.Close(MainDialog.TIMESTAMP))
    }

    @Test
    fun aWorksPasswordIsItsOwnWindowAndClosingItAnswersNothing() {
        works.start(MainWorkKind.READING_FILE) { work -> calls += "answer ${work.askInputPassword("locked.pdf", wrong = false)}" }
        settle()
        val asked = dialogs.shown.single()
        assertEquals(MainDialog.PASSWORD, asked.kind)
        assertTrue(dialogs.isOwn(asked))
        listShell.advance(1_000)
        assertFalse(works.windowShown)
        scope.launch { calls += "outside ${dialogs.askInputPassword("other.pdf", wrong = false)}" }
        settle()
        assertTrue("outside null" in calls)
        assertEquals(listOf(asked), dialogs.shown)
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertTrue("answer null" in calls)
        assertNull(works.current)
    }

    @Test
    fun anOutputPasswordAskedInAWorkStartsTheOutputAsItsContinuation() {
        works.start(MainWorkKind.MOMENTARY) { asking ->
            val password = asking.askOutputPassword { true } ?: return@start
            asking.awaitStart(MainStarter.USER)
            asking.proceed { operations.start(PdfOperationKind.SAVE_EXPORT, MainStarter.USER, work::launch) }
            calls += "password $password"
        }
        settle()
        val first = dialogs.shown.single() as MainScreenDialog.Password
        assertTrue(dialogs.isOwn(first))
        first.enter("abc")
        dialogs.acceptPassword()
        settle()
        val again = dialogs.shown.single() as MainScreenDialog.Password
        assertTrue(dialogs.isOwn(again))
        assertEquals(MainPasswordTitle.AGAIN, again.title)
        again.enter("abc")
        dialogs.acceptPassword()
        settle()
        assertStarted(PdfOperationKind.SAVE_EXPORT)
        assertTrue("password abc" in calls)
        assertNull(works.current)
    }

    @Test
    fun theCancelFreesTheScreenAtOnceOnlyForTheFileWorks() {
        for (kind in MainWorkKind.entries) {
            calls.clear()
            val gate = CompletableDeferred<Unit>()
            works.start(kind) {
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    calls += "cancelled"
                    throw e
                }
            }
            val work = works.current ?: error("no work")
            assertEquals("$kind", kind in FILE_WORKS, work.cancelEnabled)
            works.cancelPressed()
            if (kind in FILE_WORKS) {
                assertNull("$kind", works.current)
                assertTrue("$kind", operations.canStart(MainStarter.USER))
                settle()
                assertEquals("$kind", listOf("cancelled"), calls)
            } else {
                settle()
                assertSame("$kind", work, works.current)
                assertFalse("$kind", "cancelled" in calls)
                gate.complete(Unit)
                settle()
                assertNull("$kind", works.current)
            }
        }
    }

    @Test
    fun aWorkTurnsItsCancelOffAndOnForItsOwnSteps() {
        val writing = CompletableDeferred<Unit>()
        val written = CompletableDeferred<Unit>()
        works.start(MainWorkKind.SETTINGS_LOAD) { work ->
            writing.await()
            work.cancellable(false)
            written.await()
            work.cancellable(true)
            CompletableDeferred<Unit>().await()
        }
        val work = works.current ?: error("no work")
        assertTrue(work.cancelEnabled)
        writing.complete(Unit)
        settle()
        assertFalse(work.cancelEnabled)
        works.cancelPressed()
        assertSame(work, works.current)
        written.complete(Unit)
        settle()
        assertTrue(work.cancelEnabled)
        works.cancelPressed()
        assertNull(works.current)
    }

    @Test
    fun theLayerShowsFromTheStartOfTheWorkToItsEnd() {
        val gate = CompletableDeferred<Unit>()
        works.start(MainWorkKind.PROFILE_SAVE) { gate.await() }
        assertTrue(state.layerShown)
        gate.complete(Unit)
        settle()
        assertFalse(state.layerShown)
        works.start(MainWorkKind.READING_FILE) { work ->
            calls += "answer ${work.askInputPassword("locked.pdf", wrong = false)}"
            CompletableDeferred<Unit>().await()
        }
        assertTrue(dialogs.isOpen(MainDialog.PASSWORD))
        dialogs.close(MainDialog.PASSWORD)
        settle()
        assertTrue("answer null" in calls)
        assertTrue(state.layerShown)
        works.cancelPressed()
        assertFalse(state.layerShown)
    }

    @Test
    fun aWorkThatEndsBeforeItsWindowShowsLeavesNoTimerBehind() {
        val timers = listShell.waiting
        val gate = CompletableDeferred<Unit>()
        works.start(MainWorkKind.PROFILE_SAVE) { gate.await() }
        assertEquals(timers + 1, listShell.waiting)
        gate.complete(Unit)
        settle()
        assertTrue(calls.isEmpty())
        assertEquals(timers, listShell.waiting)
        listShell.advance(1_000)
        assertFalse(works.windowShown)
    }

    @Test
    fun aSharedFileIsReadAsSoonAsItArrivesOnAFreeScreenAlsoWhenItIsStopped() {
        works.takeWaiting()
        startupShell.reading = CompletableDeferred()
        state.stopped()

        works.share("one")
        settle()

        assertEquals(listOf("render closeDocuments", "read one"), calls)
        assertEquals(MainWorkKind.READING_FILE, works.current?.kind)
    }

    @Test
    fun aFileSharedBeforeTheScreenIsReadInTheStepThatAsksForIt() {
        works.share("one")

        works.takeWaiting()

        assertEquals(listOf("read one"), calls)
    }

    @Test
    fun sharedFilesAreReadOneAfterTheOtherInTheirOrder() {
        works.takeWaiting()
        val first = CompletableDeferred<Unit>()
        startupShell.reading = first
        works.share("one", "two")
        elapse(2_000)
        works.share("three")
        elapse(2_000)
        assertEquals(listOf("read one"), calls)

        first.complete(Unit)
        elapse(2_000)

        assertEquals(listOf("read one", "read two", "read three"), calls)
        assertNull(works.current)
    }

    @Test
    fun aChosenFileIsReadAsSoonAsItsWindowAnswers() {
        works.takeWaiting()
        state.away.open {}
        settle()

        state.away.answered()
        works.receive(ChosenFile("one"))
        settle()

        assertEquals(listOf("read chosen one"), calls)
    }

    @Test
    fun aChosenFileWaitsForItsTurnAndIsPartOfTheSavedStateUntilItsReadingEnds() {
        works.takeWaiting()
        val first = CompletableDeferred<Unit>()
        startupShell.reading = first
        works.share("one")
        works.receive(ChosenFile("two"))
        works.share("three")
        elapse(2_000)
        assertEquals(listOf("read one"), calls)
        assertEquals(listOf("one", "chosen two", "three"), waiting())

        val second = CompletableDeferred<Unit>()
        startupShell.reading = second
        first.complete(Unit)
        elapse(2_000)
        assertEquals(listOf("read one", "read chosen two"), calls)
        assertEquals(listOf("chosen two", "three"), waiting())

        second.complete(Unit)
        elapse(2_000)
        assertEquals(listOf("read one", "read chosen two", "read three"), calls)
        assertEquals(emptyList<String>(), waiting())
    }

    @Test
    fun aChosenSignatureWaitsForItsTurnAndIsCopiedByAWorkOfItsOwn() {
        works.takeWaiting()
        val first = CompletableDeferred<Unit>()
        startupShell.reading = first
        works.receive(ChosenFile("one"))
        works.receive(ChosenSignature("two", again = false))
        works.share("three")
        elapse(2_000)
        assertEquals(listOf("read chosen one"), calls)
        assertEquals(MainWorkKind.READING_FILE, works.current?.kind)
        assertEquals(listOf("chosen one", "signature two", "three"), waiting())

        startupShell.reading = CompletableDeferred()
        first.complete(Unit)
        elapse(RETRY_MS)
        assertEquals(listOf("read chosen one", "read signature two"), calls)
        assertEquals(MainWorkKind.SIGNATURE_IMAGE, works.current?.kind)
        assertEquals(listOf("signature two", "three"), waiting())

        works.cancelPressed()
        assertEquals(listOf("three"), waiting())
        elapse(RETRY_MS)
        assertEquals(listOf("read chosen one", "read signature two", "read three"), calls)
        assertEquals(MainWorkKind.READING_FILE, works.current?.kind)
    }

    @Test
    fun aChosenSettingsFileIsSavedOrLoadedInItsTurnAndKeptUntilItsEnd() {
        works.takeWaiting()
        for ((saves, kind) in listOf(true to MainWorkKind.SETTINGS_SAVE, false to MainWorkKind.SETTINGS_LOAD)) {
            val using = CompletableDeferred<Unit>()
            startupShell.reading = using
            works.receive(ChosenSettings("file", saves))
            settle()
            assertEquals(kind, works.current?.kind)
            assertEquals(1, waiting().size)

            using.complete(Unit)
            settle()
            assertNull(works.current)
            assertEquals(emptyList<String>(), waiting())
        }
        assertEquals(listOf("read save file", "read load file"), calls)
    }

    @Test
    fun aWorkKnowsWhetherTheUserStoppedItOrTheEndOfItsScreen() {
        val stopped = mutableListOf<Boolean>()
        for (stop in listOf(works::cancelPressed, { scope.cancel() })) {
            works.start(MainWorkKind.SIGNATURE_IMAGE) { work ->
                assertFalse(work.isCancelled)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    stopped += work.isCancelled
                }
            }
            stop()
            settle()
        }
        assertEquals(listOf(true, false), stopped)
    }

    @Test
    fun aFileIsPartOfTheSavedStateUntilItsReadingEnds() {
        works.takeWaiting()
        val first = CompletableDeferred<Unit>()
        startupShell.reading = first
        works.share("one", "two")
        settle()
        assertEquals(listOf("read one"), calls)
        assertEquals(listOf("one", "two"), waiting())

        startupShell.reading = CompletableDeferred()
        first.complete(Unit)
        elapse(RETRY_MS)
        assertEquals(listOf("read one", "read two"), calls)
        assertEquals(listOf("two"), waiting())

        works.cancelPressed()
        assertEquals(emptyList<String>(), waiting())
    }

    @Test
    fun aCancelledReadingLetsTheNextSharedFileIn() {
        works.takeWaiting()
        startupShell.reading = CompletableDeferred()
        works.share("one", "two")
        settle()

        works.cancelPressed()
        startupShell.reading = null
        elapse(RETRY_MS)

        assertEquals(listOf("read one", "read two"), calls)
    }

    @Test
    fun aSharedFileWaitsForWhateverHoldsTheScreen() {
        works.takeWaiting()
        val gate = CompletableDeferred<Unit>()
        assertWaits("page", { operations.dragStarted() }) {
            assertFalse(list.dragEnded())
            operations.dropped(changed = false)
        }
        assertWaits("finger", { state.fingerDown() }) { state.fingerUp() }
        assertWaits("window", { state.away.open {} }) { state.away.answered() }
        assertWaits("work", { works.start(MainWorkKind.PROFILE_LOAD) { gate.await() } }) { gate.complete(Unit) }
        assertWaits("update", { operations.showUpdate(null) }) { operations.hideUpdate() }
        assertWaits("reload", { operations.reload(MainReload(null, 0, restorePrevious = false, selected = null), null) }) {
            work.releaseReload(MainListCells(4, null, null, 595f, 842f))
        }
        assertWaits("operation", { operations.rotate(0) }) {
            runner.finish(null)
            operations.onState(runner.state.value)
        }
    }

    @Test
    fun anEndedScreenTakesNothing() {
        works.takeWaiting()
        operations.rotate(0)
        works.share("one")
        elapse(RETRY_MS)
        state.destroyed(finishing = false, newest = true)
        runner.finish(null)
        operations.onState(runner.state.value)
        elapse(2_000)

        assertFalse("read one" in calls)
        assertEquals(1, works.waiting.value)
    }

    private fun assertWaits(name: String, hold: () -> Unit, release: () -> Unit) {
        hold()
        works.share(name)
        elapse(2_000)
        assertFalse(name, "read $name" in calls)
        release()
        elapse(RETRY_MS)
        assertTrue(name, "read $name" in calls)
        assertNull(name, works.current)
    }

    private fun waiting() = state.saved(null).waiting.map { it.name }

    private fun settle() = scheduler.runCurrent()

    private fun assertBack(expected: MainBack) {
        val open = dialogs.reachable.asReversed().map { it.kind }
        assertEquals(expected, MainOperations.back(open, operations.progressShown, works.isWorking, state.isHeld, selected = false))
    }

    private fun elapse(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }

    private fun assertStarted(vararg expected: PdfOperationKind) = assertEquals(expected.toList(), work.started.map { it.kind })

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        override val templates = TEMPLATES
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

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

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = MainValues()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val RETRY_MS = 500L
        val TEMPLATES = FileNameTemplates("Label_1_", "Label_2_")
        val WORK_CALLS = setOf("second", "held", "update", "operation", "pending", "stopped", "ended")
        val FILE_WORKS = setOf(MainWorkKind.READING_FILE, MainWorkKind.SIGNATURE_IMAGE, MainWorkKind.SETTINGS_SAVE, MainWorkKind.SETTINGS_LOAD)
    }
}
