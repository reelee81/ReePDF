package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class MainScreenProgressTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val startupShell = FakeStartup(calls)
    private val listShell = FakeListShell(calls)
    private val state = MainScreenState(
        scope, Settings, Profiles, Shell, runner, work, startupShell, MainOperationBackup(), FakeDialogShell(calls), FakeSignatureShell(calls),
        FakeOwnShell(calls), listShell, FakeRenderer(calls), "3.68"
    )
    private val operations = state.operations
    private val looks = mutableListOf<Long>()
    private val asked = mutableListOf<Long>()
    private var slept = 0L
    private var startedAt = 0L
    private var percent: (Long) -> Int? = { null }

    init {
        state.fields.loadCurrent()
        state.started()
        state.resumed()
        state.list.loaded(MainListCells(4, null, null, 595f, 842f))
        state.list.applied(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()), 5, state.fields.layout())
        work.progress = {
            val now = listShell.now - slept
            looks += listShell.now
            MainProgressReading(now, startedAt) {
                asked += now
                percent(now)
            }
        }
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theProgressIsLookedAtEveryHalfSecondAsLongAsTheWindowIsOpen() {
        operations.rotate(0)
        listShell.advance(499)
        assertEquals(emptyList<Long>(), looks)
        listShell.advance(1_501)
        assertEquals(listOf(500L, 1_000L, 1_500L, 2_000L), looks)
        runner.finish(null)
        operations.onState(runner.state.value)
        listShell.advance(3_000)
        assertEquals(4, looks.size)
        assertEquals(0, listShell.waiting)
    }

    @Test
    fun aNewWindowIsLookedAtFromItsOwnBeginning() {
        operations.rotate(0)
        listShell.advance(900)
        operations.cancelPressed()
        listShell.advance(499)
        assertEquals(listOf(500L), looks)
        listShell.advance(501)
        assertEquals(listOf(500L, 1_400L, 1_900L), looks)
        operations.hideUpdate()
        listShell.advance(3_000)
        assertEquals(3, looks.size)
        assertEquals(0, listShell.waiting)
    }

    @Test
    fun aWindowShownAgainStartsOverWithOneLookAtATime() {
        operations.showUpdate("Restoring")
        listShell.advance(300)
        operations.showUpdate(null)
        listShell.advance(1_000)
        assertEquals(listOf(800L, 1_300L), looks)
    }

    @Test
    fun aRestoringScreenIsSilentForFiveSecondsAndThenTellsEveryChangeAtMostOnceASecond() {
        percent = { now -> (now / 500).toInt() }
        operations.showUpdate(null)
        listShell.advance(4_999)
        assertEquals(emptyList<Long>(), asked)
        assertEquals(MainOperations.PROGRESS_INDETERMINATE, operations.updateWindow?.percent)
        assertEquals(listOf("notify Updating ${MainOperations.PROGRESS_NONE}"), notes())
        listShell.advance(1_501)
        assertEquals(listOf(5_000L, 5_500L, 6_000L, 6_500L), asked)
        assertEquals(13, operations.updateWindow?.percent)
        percent = { 13 }
        listShell.advance(3_000)
        operations.hideUpdate()
        listShell.advance(3_000)
        assertEquals(
            listOf("notify Updating ${MainOperations.PROGRESS_NONE}", "notify Updating 10", "notify Updating 12", "notify Updating 13", "hideNotification"),
            notes()
        )
    }

    @Test
    fun aRunningOperationTellsItsOwnPercentAndTheScreenKeepsQuiet() {
        operations.rotate(0)
        runner.progress(40)
        listShell.advance(6_000)
        assertEquals(40, operations.operationWindow?.percent)
        assertEquals(emptyList<Long>(), asked)
        assertEquals(emptyList<String>(), notes())
    }

    @Test
    fun theTimeAPhoneSleepsDoesNotCount() {
        percent = { 30 }
        operations.showUpdate(null)
        listShell.advance(1_000)
        slept = 600_000
        listShell.advance(600_000)
        assertEquals(emptyList<Long>(), asked)
        listShell.advance(4_000)
        assertEquals(listOf(5_000L), asked)
        assertEquals(30, operations.updateWindow?.percent)
    }

    @Test
    fun anEndingScreenLooksNoMore() {
        operations.showUpdate(null)
        listShell.advance(1_000)
        startupShell.ending = true
        listShell.advance(3_000)
        assertEquals(listOf(500L, 1_000L), looks)
        assertEquals(0, listShell.waiting)
    }

    @Test
    fun aScreenThatGoesTakesItsOwnNotificationWithIt() {
        operations.showUpdate(null)
        calls.clear()
        state.destroyed(finishing = true, newest = true)
        assertEquals(listOf("render shutdown", "hideNotification", "abandonWorkspace"), calls)
        listShell.advance(3_000)
        assertEquals(emptyList<Long>(), looks)
        assertEquals(0, listShell.waiting)
    }

    @Test
    fun aScreenWithoutAWindowLeavesEveryNotificationAlone() {
        runner.start(PdfOperationKind.IMPORT, "Importing")
        calls.clear()
        state.destroyed(finishing = false, newest = true)
        assertEquals(listOf("render shutdown"), calls)
    }

    private fun notes(): List<String> = calls.filter { it.startsWith("notify ") || it == "hideNotification" }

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
