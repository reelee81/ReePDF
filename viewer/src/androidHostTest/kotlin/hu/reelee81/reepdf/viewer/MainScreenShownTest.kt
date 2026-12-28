package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class MainScreenShownTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val ownShell = FakeOwnShell(calls)
    private val listShell = FakeListShell(calls)
    private val state = screen(FakeStartup(calls))

    init {
        state.fields.loadCurrent()
        state.list.loaded(MainListCells(2, null, null, 595f, 842f))
        listShell.shown = 0..1
        runner.recordsScreens = true
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theRunnerHearsOfTheWindowBeforeTheScreenWakesAndTheObservingIsTheLastStep() {
        state.whileShown(::observe)
        assertCalls()
        state.started()
        assertCalls("screen shown", "render retainOnly [init|0, init|1]", "render focus [init|0, init|1]", "render request init|0 0", "render request init|1 1", "observe")
        state.stopped()
        assertCalls("the observing ends", "screen hidden", "render closeDocuments")
    }

    @Test
    fun theObservingBeginsAgainAtEveryShowingAndOnlyThen() {
        state.started()
        state.whileShown(::observe)
        assertEquals(listOf("observe"), observing())
        repeat(2) {
            state.stopped()
            state.started()
        }
        assertEquals(listOf("observe", "the observing ends", "observe", "the observing ends", "observe"), observing())
        state.stopped()
        calls.clear()
        state.whileShown(::observe)
        assertEquals(emptyList<String>(), observing())
        state.started()
        assertEquals(listOf("observe"), observing())
        scope.cancel()
        assertEquals(listOf("observe", "the observing ends"), observing())
    }

    @Test
    fun underAnOwnScreenTheWindowIsStillShown() {
        state.whileShown(::observe)
        state.started()
        state.own.openViewer(MainViewerRequest("/cache/nup_temp.pdf", "Label_1_.pdf", 0))
        state.stopped()
        state.started()
        assertEquals(
            listOf("screen shown", "observe", "the observing ends", "screen hidden", "screen shown", "observe"),
            calls.filter { it.startsWith("screen ") || it in observing() }
        )
    }

    @Test
    fun anEndingInTheBackgroundIsTakenOverAtTheReturnAndAnEarlierStateIsNotSeenTwice() {
        val seen = mutableListOf<PdfOperationState>()
        state.whileShown { runner.state.collect(seen::add) }
        state.started()
        runner.start(PdfOperationKind.ROTATION, "Rotation")
        state.stopped()
        runner.progress(40)
        runner.finish(null)
        assertEquals(listOf("Idle", "Running"), seen.map { it.javaClass.simpleName })
        state.started()
        assertEquals(listOf("Idle", "Running", "Done"), seen.map { it.javaClass.simpleName })
    }

    @Test
    fun aLeavingScreenLeavesTheEndOfAnOperationToTheNextOne() {
        val leaving = FakeStartup(calls)
        runner.start(PdfOperationKind.IMPORT, "Importing")
        val screens = listOf(leaving, FakeStartup(calls)).map(::screen)
        for (screen in screens) {
            screen.operations.freshStart()
            screen.whileShown { runner.state.collect(screen.operations::onState) }
            screen.started()
        }
        assertEquals(listOf(true, true), screens.map { it.operations.updateShown })
        leaving.ending = true
        runner.cancelled()
        assertEquals(listOf(true, false), screens.map { it.operations.updateShown })
        assertEquals(PdfOperationState.Idle, runner.state.value)
    }

    private fun screen(startup: FakeStartup) = MainScreenState(
        scope, Settings, Profiles, Shell, runner, work, startup, MainOperationBackup(), FakeDialogShell(calls), FakeSignatureShell(calls),
        ownShell, listShell, FakeRenderer(calls), "3.68"
    )

    private suspend fun observe() {
        calls += "observe"
        try {
            awaitCancellation()
        } finally {
            calls += "the observing ends"
        }
    }

    private fun observing(): List<String> = calls.filter { it == "observe" || it == "the observing ends" }

    private fun assertCalls(vararg expected: String) {
        assertEquals(expected.toList(), calls.toList())
        calls.clear()
    }

    private object Shell : MainScreenShell {
        override val templates = FileNameTemplates("Label_1_", "Label_2_")
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }

    private object Settings : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = MemorySettings().locked(block)
    }

    private object Profiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = MainValues()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }
}
