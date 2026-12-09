package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MainThumbnailsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val listShell = FakeListShell(calls)
    private val renderer = FakeRenderer(calls)
    private val state = MainScreenState(
        scope, FakeSettings(), FakeProfiles(), FakeShell(), runner, work, FakeStartup(calls), MainOperationBackup(), FakeDialogShell(calls),
        FakeSignatureShell(calls), listShell, renderer, "3.35"
    )
    private val thumbnails = state.thumbnails
    private val list = state.list

    init {
        state.started()
        state.resumed()
        load(30)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aKeyIsTheDocumentAndTheGroupShownInTheSlot() {
        assertEquals("init|0", thumbnails.key(0))
        list.dragStarted()
        list.dragMoved(0, 2)
        assertEquals("init|1", thumbnails.key(0))
        assertEquals("init|0", thumbnails.key(2))
        list.dragEnded()
        list.dragFinished()
        thumbnails.reset("layoutChange:ROTATION")
        assertEquals("layoutChange:ROTATION|1|1", thumbnails.key(0))
        thumbnails.reset("layoutChange:ROTATION")
        assertEquals("layoutChange:ROTATION|2|1", thumbnails.key(0))
    }

    @Test
    fun theShownCellsAreAskedWithFourAroundAndSixMoreAreKept() {
        renderer.failed += "init|7"
        renderer.draw("init|8")
        renderer.pending += "init|9"
        listShell.shown = 10..13
        thumbnails.requestShown()
        assertCalls(
            "render retainOnly ${keys(0..23).sorted()}",
            "render focus ${keys(6..17)}",
            "render request init|6 6",
            "render request init|10 10",
            "render request init|11 11",
            "render request init|12 12",
            "render request init|13 13",
            "render request init|14 14",
            "render request init|15 15",
            "render request init|16 16",
            "render request init|17 17"
        )
    }

    @Test
    fun theWindowStaysInsideTheList() {
        listShell.shown = 27..29
        thumbnails.requestShown()
        assertEquals("render retainOnly ${keys(17..29).sorted()}", calls.first())
        assertEquals("render focus ${keys(23..29)}", calls[1])
    }

    @Test
    fun theFirstRequestFallsBackToTheTopOfTheList() {
        thumbnails.requestFirst()
        assertEquals("render focus ${keys(0..4)}", calls[1])
        calls.clear()
        listShell.shown = 20..21
        thumbnails.requestFirst()
        assertEquals("render focus ${keys(16..25)}", calls[1])
    }

    @Test
    fun nothingIsAskedWithoutShownCellsOrInAnEmptyList() {
        thumbnails.requestShown()
        load(0)
        listShell.shown = 0..0
        thumbnails.requestShown()
        thumbnails.requestFirst()
        assertCalls()
    }

    @Test
    fun aPauseCancelsTheRequestsUntilTheOperationEnds() {
        listShell.shown = 0..1
        state.operations.rotate(0)
        assertTrue("render cancelAll" in calls)
        calls.clear()
        thumbnails.requestShown()
        assertCalls()
        runner.finish(null)
        state.operations.onState(runner.state.value)
        calls.clear()
        thumbnails.requestShown()
        assertTrue("render request init|0 0" in calls)
    }

    @Test
    fun aStoppedListPlansTheWindowButAsksNothingUntilItStartsAgain() {
        listShell.shown = 0..1
        state.stopped()
        assertCalls("render closeDocuments")
        calls.clear()
        thumbnails.requestShown()
        thumbnails.request(thumbnails.look(3))
        assertCalls("render retainOnly ${keys(0..11).sorted()}", "render focus ${keys(0..5)}")
        calls.clear()
        state.started()
        assertCalls(
            "render retainOnly ${keys(0..11).sorted()}",
            "render focus ${keys(0..5)}",
            "render request init|0 0",
            "render request init|1 1",
            "render request init|2 2",
            "render request init|3 3",
            "render request init|4 4",
            "render request init|5 5"
        )
    }

    @Test
    fun aHandedOverOperationKeepsTheDocumentsOpenUntilItsListShows() {
        list.applied(PageArrays(IntArray(30), IntArray(30) { 5 }, emptyMap()), 5, state.fields.layout())
        state.operations.rotate(0)
        runner.finish(FakeResult(MainApplied(list.arrays, 5, state.fields.layout(), emptyList(), cleared = false, pageSizes = null)))
        state.operations.onState(runner.state.value)
        calls.clear()
        state.stopped()
        assertCalls()
        work.releaseReload()
        assertEquals("render closeDocuments", calls.last())
        state.started()
        state.operations.rotate(0)
        runner.finish(FakeResult(MainApplied(list.arrays, 5, state.fields.layout(), emptyList(), cleared = false, pageSizes = null)))
        state.operations.onState(runner.state.value)
        calls.clear()
        work.releaseReload()
        assertTrue("render closeDocuments" !in calls)
    }

    @Test
    fun aResetClosesTheDocumentsForgetsTheWaitersAndEmptiesTheCache() {
        renderer.draw("init|0")
        thumbnails.reset("workspaceFilesCleared")
        assertCalls("render closeDocuments", "list thumbnailsReset", "render clear")
        calls.clear()
        listShell.shown = 0..0
        thumbnails.requestShown()
        assertTrue("render request workspaceFilesCleared|1|0 0" in calls)
    }

    @Test
    fun aBoundCellReadsThePendingStateBeforeTheCache() {
        renderer.pending += "init|2"
        renderer.pendingAsked = { key -> renderer.draw(key) }
        val look = thumbnails.look(2)
        assertEquals("init|2", look.key)
        assertEquals(2, look.group)
        assertTrue(look.pending)
        assertNotNull(look.image)
    }

    @Test
    fun aResetDuringAPauseKeepsThePause() {
        listShell.shown = 0..1
        state.operations.rotate(0)
        thumbnails.reset("during")
        calls.clear()
        thumbnails.requestShown()
        assertCalls()
    }

    @Test
    fun aBoundCellStillAsksDuringAPause() {
        state.operations.rotate(0)
        calls.clear()
        thumbnails.request(thumbnails.look(4))
        assertCalls("render request init|4 4")
    }

    @Test
    fun aBoundCellAsksOnlyWhileTheListRuns() {
        val look = thumbnails.look(4)
        thumbnails.request(look)
        assertCalls("render request init|4 4")
        state.stopped()
        calls.clear()
        thumbnails.request(look)
        assertCalls()
    }

    @Test
    fun aFinishedThumbnailReachesTheListAndTheWaitingReload() {
        val arrived = mutableListOf<String>()
        thumbnails.arrived = { arrived += it }
        val image = renderer.draw("init|3")
        thumbnails.finished("init|3", image)
        thumbnails.finished("init|4", null)
        assertCalls("list arrived init|3")
        assertEquals(listOf("init|3", "init|4"), arrived)
        assertSame(image, thumbnails.image("init|3"))
    }

    @Test
    fun aDestroyedScreenShutsTheRendererDownAndAsksNothingMore() {
        listShell.shown = 0..1
        state.destroyed(finishing = false, newest = true)
        assertEquals("render shutdown", calls.first())
        calls.clear()
        thumbnails.requestShown()
        assertCalls()
    }

    @Test
    fun aNewDocumentKeyNeverRepeats() {
        val first = thumbnails.key(0)
        thumbnails.reset("cancelLongRunningWorkAndCleanup")
        val second = thumbnails.key(0)
        thumbnails.reset("cancelLongRunningWorkAndCleanup")
        assertNotEquals(first, second)
        assertNotEquals(second, thumbnails.key(0))
    }

    private fun load(groups: Int) = list.loaded(MainListCells(groups, null, null, 595f, 842f))

    private fun keys(slots: IntRange): List<String> = slots.map { "init|$it" }

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls)

    private class FakeShell : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override val hasWorkFile = true

        override fun show(texts: List<MainField>) = Unit

        override fun showSwitches() = Unit

        override fun refresh(field: MainField) = Unit

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun dropFocus(field: MainField) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit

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

    private class FakeSettings : MainScreenSettings {
        private val store = FakeStore()

        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }
}
