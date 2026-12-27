package hu.reelee81.reepdf.viewer

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ViewerTextAppsTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val state = ViewerState("test.pdf", true, scope)
    private val apps = state.textApps
    private val screen = Screen()
    private val menu = ViewerSelectionActions(scope, state, screen)
    private val document = FakeTextDocument(10).apply {
        words = { _, _ -> uprightWord(ViewerTextPoint(10f, 25f), ViewerTextPoint(50f, 25f), floatArrayOf(10f, 20f, 50f, 30f)) }
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun theListIsUnknownUntilItIsReadForTheFirstTime() {
        assertNull(apps.list)
        apps.refresh(screen)
        assertNull(apps.list)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE, READ_ALOUD), apps.list)
    }

    @Test
    fun aSlowFirstReadHoldsTheMenuBackOnlyForAMoment() {
        val slow = CompletableDeferred<List<ViewerTextApp>>()
        screen.read = { slow.await() }
        apps.refresh(screen)
        advance(ViewerTextApps.FIRST_WAIT_MS - 1)
        assertNull(apps.list)
        advance(1)
        assertEquals(emptyList<ViewerTextApp>(), apps.list)
        slow.complete(listOf(READ_ALOUD))
        scheduler.runCurrent()
        assertEquals(listOf(READ_ALOUD), apps.list)
    }

    @Test
    fun aFailedReadKeepsWhatIsKnown() {
        screen.read = { throw IllegalStateException("broken package") }
        refreshed()
        assertEquals(emptyList<ViewerTextApp>(), apps.list)
        screen.read = { listOf(TRANSLATE) }
        refreshed()
        screen.read = { throw IllegalStateException("broken package") }
        refreshed()
        assertEquals(listOf(TRANSLATE), apps.list)
    }

    @Test
    fun theSameListIsNoChangeForTheOpenMenu() {
        screen.read = { listOf(TRANSLATE.copy()) }
        refreshed()
        val shown = apps.list
        refreshed()
        assertSame(shown, apps.list)
    }

    @Test
    fun onlyTheLatestReadCounts() {
        val old = CompletableDeferred<List<ViewerTextApp>>()
        screen.read = { old.await() }
        refreshed()
        screen.read = { listOf(READ_ALOUD) }
        refreshed()
        old.complete(listOf(TRANSLATE))
        advance(ViewerTextApps.FIRST_WAIT_MS)
        assertEquals(listOf(READ_ALOUD), apps.list)
    }

    @Test
    fun anAppThatIsGoneLeavesTheMenu() {
        refreshed()
        screen.read = { listOf(READ_ALOUD) }
        apps.open(READ_ALOUD, "word", screen)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE, READ_ALOUD), apps.list)
        screen.installed = setOf(READ_ALOUD)
        apps.open(TRANSLATE, "word", screen)
        scheduler.runCurrent()
        assertEquals(listOf(READ_ALOUD), apps.list)
        assertEquals(listOf(READ_ALOUD to "word"), screen.opened)
    }

    @Test
    fun theTextOfThePagesGoesToTheAppAndTheSelectionStays() {
        val range = select()
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE to "p2\np3\np4"), screen.opened)
        assertEquals(range, state.selection.range)
        assertEquals(emptyList<String>(), screen.copied)
    }

    @Test
    fun anAppNeverOpensAfterTheSelectionItWasAskedForIsGone() {
        select()
        document.pageTexts = { page ->
            if (page == 3) state.selection.clear()
            "p$page"
        }
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        select()
        document.pageTexts = { page ->
            if (page == 3) state.selection.selectAll(7)
            "x".repeat(ViewerSelection.MAX_COPY_CHARS / 2)
        }
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(emptyList<Pair<ViewerTextApp, String>>(), screen.opened)
        assertEquals(emptyList<String>(), screen.messages)
    }

    @Test
    fun copyTakesTheSelectionAwayButNeverANewerOne() {
        select()
        menu.copy(TOO_LARGE)
        scheduler.runCurrent()
        assertNull(state.selection.range)

        select()
        document.pageTexts = { page ->
            if (page == 3) state.selection.selectAll(7)
            "p$page"
        }
        menu.copy(TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf("p2\np3\np4", "p2\np3\np4"), screen.copied)
        assertEquals(7..7, state.selection.pages)
    }

    @Test
    fun whatIsChosenWhileTheLastPageIsCopiedIsNotLost() {
        val later = listOf(
            7..7 to { state.selection.selectAll(7) },
            6..6 to { state.selection.selectWord(6, ViewerTextPoint(20f, 25f), 3f) }
        )
        for ((pages, choose) in later) {
            select()
            document.pageTexts = { page ->
                if (page == 4) choose()
                "p$page"
            }
            menu.copy(TOO_LARGE)
            scheduler.runCurrent()
            assertEquals("p2\np3\np4", screen.copied.last())
            assertEquals(pages, state.selection.pages)
            assertFalse(state.selection.isChanging)
        }
    }

    @Test
    fun aHandleHeldWhileTheLastPageIsReadIsNotTakenAway() {
        for (use in listOf({ menu.copy(TOO_LARGE) }, { menu.open(TRANSLATE, TOO_LARGE) })) {
            for (moved in listOf(null, ViewerTextPoint(90f, 25f))) {
                val range = select()
                document.pageTexts = { page ->
                    if (page == 4) {
                        state.selection.beginDrag(ViewerSelection.Handle.END)
                        moved?.let { state.selection.dragTo(4, it) }
                    }
                    "p$page"
                }
                use()
                scheduler.runCurrent()
                assertEquals(ViewerSelection.Handle.END, state.selection.dragged)
                assertEquals(range.copy(last = ViewerSelection.Anchor(4, moved ?: range.last.point)), state.selection.range)
            }
        }
        assertEquals(2, screen.copied.size)
        assertEquals(emptyList<Pair<ViewerTextApp, String>>(), screen.opened)
    }

    @Test
    fun aDocumentClosedWhileItIsCopiedLeavesTheClipboardAlone() {
        select()
        document.pageTexts = { page ->
            if (page == 3) state.close()
            check(page < 3) { "The document is closed" }
            "p$page"
        }
        menu.copy(TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(emptyList<String>(), screen.copied)
        assertEquals(emptyList<String>(), screen.messages)
    }

    @Test
    fun aPageThatCannotBeReadCountsAsEmpty() {
        select()
        document.pageTexts = { page ->
            check(page != 3) { "broken page" }
            "p$page"
        }
        menu.copy(TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf("p2\n\np4"), screen.copied)
    }

    @Test
    fun theMenuComesBackWithTheLastPlaceOfTheHandle() {
        select()
        document.caretGated = true
        state.selection.beginDrag(ViewerSelection.Handle.END)
        state.selection.dragTo(3, ViewerTextPoint(90f, 40f))
        scheduler.runCurrent()
        state.selection.endDrag()
        assertEquals(ViewerSelection.Handle.END, state.selection.dragged)
        document.openGate()
        scheduler.runCurrent()
        assertNull(state.selection.dragged)
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE to "p2\np3"), screen.opened)
    }

    @Test
    fun aTooLargeSelectionOnlyGetsAMessage() {
        val range = select()
        document.pageTexts = { "x".repeat(ViewerSelection.MAX_COPY_CHARS) }
        menu.copy(TOO_LARGE)
        scheduler.runCurrent()
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf(TOO_LARGE, TOO_LARGE), screen.messages)
        assertEquals(range, state.selection.range)
        assertEquals(emptyList<String>(), screen.copied)
        assertEquals(emptyList<Pair<ViewerTextApp, String>>(), screen.opened)
    }

    @Test
    fun whileTheTextIsReadAnotherPressDoesNothing() {
        select()
        menu.open(TRANSLATE, TOO_LARGE)
        menu.copy(TOO_LARGE)
        menu.open(READ_ALOUD, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE to "p2\np3\np4"), screen.opened)
        assertEquals(emptyList<String>(), screen.copied)
        menu.open(READ_ALOUD, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(listOf(TRANSLATE, READ_ALOUD), screen.opened.map { it.first })
    }

    @Test
    fun aSelectionWithoutTextOpensNothing() {
        select()
        document.pageTexts = { "" }
        state.selection.selectAll(2)
        menu.open(TRANSLATE, TOO_LARGE)
        scheduler.runCurrent()
        assertEquals(emptyList<Pair<ViewerTextApp, String>>(), screen.opened)
        assertEquals(2..2, state.selection.pages)
    }

    private fun refreshed() {
        apps.refresh(screen)
        scheduler.runCurrent()
    }

    private fun advance(ms: Long) {
        scheduler.advanceTimeBy(ms.milliseconds)
        scheduler.runCurrent()
    }

    private fun select(): ViewerSelection.Range {
        document.pageTexts = { "p$it" }
        state.selection.attach(document)
        state.selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        scheduler.runCurrent()
        state.selection.onVisible(2..4)
        scheduler.runCurrent()
        state.selection.beginDrag(ViewerSelection.Handle.END)
        state.selection.dragTo(4, ViewerTextPoint(70f, 40f))
        scheduler.runCurrent()
        state.selection.endDrag()
        return checkNotNull(state.selection.range)
    }

    private class Screen : ViewerActions {
        var read: suspend () -> List<ViewerTextApp> = { listOf(TRANSLATE, READ_ALOUD) }
        var installed = setOf(TRANSLATE, READ_ALOUD)
        val opened = mutableListOf<Pair<ViewerTextApp, String>>()
        val copied = mutableListOf<String>()
        val messages = mutableListOf<String>()

        override suspend fun textApps(): List<ViewerTextApp> = read()

        override fun openTextApp(app: ViewerTextApp, text: String): Boolean {
            if (app !in installed) return false
            opened += app to text
            return true
        }

        override fun onCopy(text: String) {
            copied += text
        }

        override fun onMessage(text: String) {
            messages += text
        }

        override fun onBack() = Unit

        override fun onCancelWait() = Unit

        override fun clipboardHasText(): Boolean = false

        override fun clipboardText(): String? = null
    }

    private companion object {
        val TRANSLATE = ViewerTextApp("Translate", "one/translate")
        val READ_ALOUD = ViewerTextApp("Read aloud", "two/reader")
        const val TOO_LARGE = "too large"
    }
}
