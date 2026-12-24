package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerStateEditTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val state = ViewerState("test.pdf", true, scope)
    private val document = MarkDocument()

    @After
    fun tearDown() {
        state.close()
        scope.cancel()
    }

    private fun opened() {
        state.open(ViewerWait.Reason.OPENING, 0) { document }
        state.onSize(VIEW_WIDTH, VIEW_HEIGHT, SPACING)
    }

    private fun assertCaret(expected: Int) {
        val open = checkNotNull(state.editor.typing)
        assertEquals(expected, open.cursor)
        assertEquals(expected, open.anchor)
        assertFalse(open.touch)
    }

    private fun drawSomething() {
        state.editor.beginStroke(0, ViewerTextPoint(10f, 10f), 1f, 5f)
        state.editor.extendStroke(ViewerTextPoint(50f, 10f))
        state.editor.endStroke()
    }

    @Test
    fun editingStartsOnlyOnAnOpenDocumentAndEndsSearchAndSelection() {
        state.startEditing()
        assertFalse(state.editor.isActive)
        opened()
        state.startSearch()
        assertTrue(state.search.isActive)

        state.startEditing()

        assertTrue(state.editor.isActive)
        assertFalse(state.search.isActive)
        assertFalse(state.selection.isActive)
    }

    private fun arrival(): MutableList<String> {
        val decided = mutableListOf<String>()
        val waiting = MutableStateFlow(1)
        scope.launch { state.waitingFiles.follow(waiting) { decided += "left" } }
        Snapshot.sendApplyNotifications()
        return decided
    }

    private fun assertStays() {
        assertTrue(arrival().isEmpty())
        assertTrue(state.waitingFiles.isDue)
        state.waitingFiles.shown()
    }

    private fun assertLeaves() {
        assertEquals(listOf("left"), arrival())
        assertFalse(state.waitingFiles.isDue)
    }

    @Test
    fun aSharedFileClosesTheViewerUnlessSomethingInItIsNotSaved() {
        val editor = state.editor
        editor.textFonts = ViewerTextFonts { File("src/androidMain/res/font/roboto_regular.ttf").readBytes() }
        assertLeaves()
        opened()
        assertLeaves()
        state.startSearch()
        assertLeaves()
        state.startEditing()
        assertLeaves()

        editor.beginStroke(0, ViewerTextPoint(10f, 10f), 1f, 5f)
        assertStays()
        editor.extendStroke(ViewerTextPoint(50f, 10f))
        editor.endStroke()
        assertStays()
        editor.undo()
        assertLeaves()

        editor.selectTool(ViewerEditTool.TEXT)
        editor.tapText(0, ViewerTextPoint(20f, 20f), 100f, 200f, 2f)
        assertStays()
        editor.commitTyping()
        assertLeaves()

        editor.openSignaturePad(0)
        assertStays()
        editor.signatures.cancelPad()
        assertLeaves()
    }

    @Test
    fun aSharedFileWaitsForTheRunningSaveAndThenClosesTheViewerOnlyIfItSucceeded() {
        val saving = ArrayDeque(List(2) { CompletableDeferred<ViewerEditSaveResult>() })
        val results = saving.toList()
        state.editSaver = { saving.removeFirst().await() }
        opened()
        state.startEditing()
        drawSomething()
        state.saveEdits()

        val failed = arrival()
        assertFalse(state.waitingFiles.isDue)
        results[0].complete(ViewerEditSaveResult.Failed("disk full"))
        Snapshot.sendApplyNotifications()
        assertTrue(failed.isEmpty())
        assertTrue(state.waitingFiles.isDue)
        assertTrue(state.editMessage is ViewerEditMessage.SaveFailed)
        state.waitingFiles.shown()

        state.saveEdits()
        val saved = arrival()
        assertTrue(saved.isEmpty())
        val reopening = CompletableDeferred<ViewerDocument>()
        results[1].complete(ViewerEditSaveResult.Saved { reopening.await() })
        Snapshot.sendApplyNotifications()
        assertEquals(ViewerWait.Reason.OPENING_EDITED, state.waitReason)
        assertEquals(listOf("left"), saved)
        assertFalse(state.waitingFiles.isDue)
    }

    @Test
    fun backClosesTheQuestionThenThePanelThenAsksBeforeLeaving() {
        opened()
        state.startEditing()
        drawSomething()
        state.editor.tapSwatch()

        assertTrue(state.handleBack())
        assertNull(state.editor.panel)
        assertTrue(state.handleBack())
        assertEquals(ViewerEditQuestion.EXIT, state.editor.question)
        assertTrue(state.handleBack())
        assertNull(state.editor.question)
        assertTrue(state.editor.isActive)
    }

    @Test
    fun backTakesTheSelectionInTheTextBoxAwayBeforeItClosesTheBox() {
        val editor = state.editor
        editor.textFonts = ViewerTextFonts { File("src/androidMain/res/font/roboto_regular.ttf").readBytes() }
        opened()
        state.startEditing()
        editor.selectTool(ViewerEditTool.TEXT)
        editor.tapText(0, ViewerTextPoint(20f, 20f), 100f, 200f, 2f)
        editor.typeText("word", 4)
        editor.selectAllTyped()
        editor.tapSwatch()

        assertTrue(state.handleBack())
        assertCaret(4)
        assertEquals("word", editor.typing?.mark?.text?.text)
        assertEquals(ViewerEditPanel.COLORS, editor.panel)
        assertTrue(state.handleBack())
        assertNull(editor.panel)
        assertTrue(state.handleBack())
        assertNull(editor.typing)
        assertNull(editor.question)

        editor.tapText(0, ViewerTextPoint(20f, 20f), 100f, 200f, 2f)
        editor.moveCaret(1, 3)
        assertTrue(state.handleBack())
        assertCaret(1)
    }

    @Test
    fun backClosesTheSignaturePadAndTheDeleteQuestionBeforeThePanel() {
        val store = MemoryStore()
        state.editor.signatures.attach(store)
        opened()
        state.startEditing()
        state.editor.tapTool(ViewerEditTool.SIGNATURE)
        state.editor.tapTool(ViewerEditTool.SIGNATURE)
        state.editor.openSignaturePad(0)

        assertTrue(state.handleBack())
        assertNull(state.editor.signatures.pad)
        assertEquals(ViewerEditPanel.SIGNATURES, state.editor.panel)

        store.saved[1] = ViewerSignature(2f, listOf(floatArrayOf(0.1f, 0.1f)))
        state.editor.signatures.load()
        state.editor.signatures.askDelete(1)
        assertTrue(state.handleBack())
        assertNull(state.editor.signatures.deleting)
        assertTrue(state.editor.signatures.saved[1] != null)
        assertEquals(ViewerEditPanel.SIGNATURES, state.editor.panel)
        assertTrue(state.handleBack())
        assertNull(state.editor.panel)
    }

    @Test
    fun theTextMenuStaysHiddenUnderEverythingThatOpensOverThePages() {
        val store = MemoryStore()
        store.saved[1] = ViewerSignature(2f, listOf(floatArrayOf(0.1f, 0.1f)))
        state.editor.signatures.attach(store)
        val opening = CompletableDeferred<ViewerDocument>()
        state.open(ViewerWait.Reason.OPENING, 0) { opening.await() }
        assertFalse(state.showsTextMenu)
        opening.complete(document)
        state.onSize(VIEW_WIDTH, VIEW_HEIGHT, SPACING)
        assertTrue(state.showsTextMenu)
        state.startEditing()
        assertTrue(state.showsTextMenu)

        state.editor.tapSwatch()
        assertFalse(state.showsTextMenu)
        state.editor.closePanel()
        assertTrue(state.showsTextMenu)

        state.editor.question = ViewerEditQuestion.ERASE_ALL
        assertFalse(state.showsTextMenu)
        state.editor.question = null
        assertTrue(state.showsTextMenu)

        state.editor.openSignaturePad(0)
        state.editor.closePanel()
        assertNotNull(state.editor.signatures.pad)
        assertFalse(state.showsTextMenu)
        state.editor.signatures.cancelPad()
        assertTrue(state.showsTextMenu)

        state.editor.signatures.load()
        state.editor.signatures.askDelete(1)
        assertFalse(state.showsTextMenu)
        state.editor.signatures.dismissDelete()
        assertTrue(state.showsTextMenu)
    }

    @Test
    fun backDoesNothingWhileASignatureLineIsBeingDrawn() {
        state.editor.signatures.attach(MemoryStore())
        opened()
        state.startEditing()
        state.editor.openSignaturePad(0)
        val pad = state.editor.signatures.pad!!

        pad.begin(0.1f, 0.1f, 0.01f)
        assertTrue(state.handleBack())
        assertSame(pad, state.editor.signatures.pad)
        pad.extend(0.3f, 0.2f)
        pad.end(0.3f, 0.2f)
        assertTrue(state.handleBack())

        assertNull(state.editor.signatures.pad)
        assertTrue(state.editor.isActive)
    }

    @Test
    fun backFirstClosesAnOpenTextBoxThenAsksBeforeLeaving() {
        opened()
        state.startEditing()
        typeSomething("Back")

        assertTrue(state.handleBack())
        assertNull(state.editor.typing)
        assertNull(state.editor.question)
        assertEquals("Back", state.editor.plan().added.getValue(0).single().text?.text)
        assertTrue(state.handleBack())
        assertEquals(ViewerEditQuestion.EXIT, state.editor.question)
    }

    @Test
    fun savingTakesTheOpenTextBoxAlong() {
        opened()
        state.startEditing()
        typeSomething("Saved")
        var plan: ViewerEditPlan? = null
        state.editSaver = { chosen ->
            plan = chosen
            ViewerEditSaveResult.Saved { MarkDocument() }
        }

        state.saveEdits()

        assertEquals("Saved", plan?.added?.get(0)?.single()?.text?.text)
        assertFalse(state.editor.isActive)
    }

    private fun typeSomething(text: String) {
        state.editor.textFonts = ViewerTextFonts { weight -> File("src/androidMain/res/font/roboto_${FONT_FILES.getValue(weight)}.ttf").readBytes() }
        state.editor.selectTool(ViewerEditTool.TEXT)
        state.editor.tapText(0, ViewerTextPoint(50f, 100f), PAGE_WIDTH, PAGE_HEIGHT, 2f)
        state.editor.typeText(text, text.length)
    }

    @Test
    fun theOpenBoxIsReportedWhereItIsDrawnAndItsHandlesOnlyForATouchedSelection() {
        opened()
        state.startEditing()
        assertEquals(0, state.editor.undoSteps)
        assertNull(state.typedBox())
        typeSomething("Back home")
        val open = checkNotNull(state.editor.typing)
        val text = checkNotNull(open.mark.text)
        val font = checkNotNull(state.editor.textFonts).font(text.weight)

        for (index in listOf(0, 4, 9)) {
            val (top, bottom) = ViewerTypedLayout.caretLine(font, text, index)
            val (shownTop, shownBottom) = checkNotNull(state.typedCaretLine(index))
            assertNear(checkNotNull(state.screenRect(0, Rect(top.x, top.y, top.x, top.y))).topLeft, shownTop)
            assertNear(checkNotNull(state.screenRect(0, Rect(bottom.x, bottom.y, bottom.x, bottom.y))).topLeft, shownBottom)
        }
        val shown = ViewerTypedPlacement.shown(text, font, PAGE_WIDTH, PAGE_HEIGHT)
        val box = checkNotNull(state.screenRect(0, Rect(shown[0], shown[1], shown[2], shown[3])))
        assertEquals(box, state.typedBox())
        assertEquals(1, state.editor.undoSteps)
        assertFalse(state.editor.showsTypedHandles)

        state.editor.selectText(0, ViewerTextPoint(52f, 100f))
        state.editor.endSelecting()
        assertTrue(state.editor.showsTypedHandles)
        assertEquals(1, state.editor.undoSteps)
        state.editor.moveCaret(2, 0)
        assertFalse(state.editor.showsTypedHandles)
        state.editor.selectAllTyped()
        assertTrue(state.editor.showsTypedHandles)

        val zoom = checkNotNull(state.viewport).zoom
        assertTrue(state.editor.grabText(0, ViewerTextPoint(60f, 95f), 1f, 2f, 1f))
        state.editor.dragText(ViewerTextPoint(80f, 105f))
        val dragged = checkNotNull(state.typedBox())
        assertEquals(box.left + 20f * zoom, dragged.left, 0.01f)
        assertEquals(box.top + 10f * zoom, dragged.top, 0.01f)
        assertNear(dragged.topLeft, checkNotNull(state.typedCaretLine(0)).first)
        state.editor.endTextDrag()
        assertEquals(2, state.editor.undoSteps)

        state.editor.togglePause()
        assertNull(state.typedCaretLine(0))
        assertFalse(state.editor.showsTypedHandles)
        assertEquals(2, state.editor.undoSteps)
        state.editor.undo()
        assertEquals(1, state.editor.undoSteps)
    }

    private fun assertNear(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.01f)
        assertEquals(expected.y, actual.y, 0.01f)
    }

    @Test
    fun backWithoutChangesLeavesEditingAtOnce() {
        opened()
        state.startEditing()

        assertTrue(state.handleBack())

        assertFalse(state.editor.isActive)
        assertFalse(state.handleBack())
    }

    @Test
    fun nothingToSaveIsOnlyToldAndTheSaverIsNotCalled() {
        opened()
        state.startEditing()
        var calls = 0
        state.editSaver = { calls++; ViewerEditSaveResult.Unchanged }

        state.saveEdits()

        assertEquals(0, calls)
        assertSame(ViewerEditMessage.NothingToSave, state.editMessage)
        state.messageShown()
        assertNull(state.editMessage)
        assertTrue(state.editor.isActive)
    }

    @Test
    fun aSavedEditReopensTheSavedDocumentForReading() {
        opened()
        state.startEditing()
        drawSomething()
        val saved = MarkDocument()
        var plan: ViewerEditPlan? = null
        state.editSaver = { chosen ->
            plan = chosen
            ViewerEditSaveResult.Saved { saved }
        }

        state.saveEdits()

        assertEquals(1, plan?.added?.get(0)?.size)
        assertFalse(state.editor.isActive)
        assertNull(state.waitReason)
        assertTrue(document.closed)
        assertNull(state.editMessage)
    }

    @Test
    fun anUnchangedSaveLeavesEditingWithAMessage() {
        opened()
        state.startEditing()
        state.editor.eraseAll()
        state.editSaver = { ViewerEditSaveResult.Unchanged }

        state.saveEdits()

        assertFalse(state.editor.isActive)
        assertSame(ViewerEditMessage.NothingToSave, state.editMessage)
        assertNull(state.waitReason)
    }

    @Test
    fun aFailedSaveKeepsEditingAndTellsWhy() {
        opened()
        state.startEditing()
        drawSomething()
        state.editSaver = { ViewerEditSaveResult.Failed("disk full") }

        state.saveEdits()

        assertTrue(state.editor.isActive)
        assertEquals(1, state.editor.addedMarks(0).size)
        assertEquals("disk full", (state.editMessage as ViewerEditMessage.SaveFailed).text)
        assertNull(state.waitReason)
    }

    @Test
    fun aCancelledSaveKeepsEveryMark() {
        opened()
        state.startEditing()
        drawSomething()
        val never = CompletableDeferred<ViewerEditSaveResult>()
        state.editSaver = { never.await() }

        state.saveEdits()
        assertEquals(ViewerWait.Reason.SAVING_EDITS, state.waitReason)
        state.cancelSave()

        assertNull(state.waitReason)
        assertTrue(state.editor.isActive)
        assertEquals(1, state.editor.addedMarks(0).size)
        assertNull(state.editMessage)
    }

    @Test
    fun erasingTheShownPagesSparesThePartlyVisibleNeighbor() {
        opened()
        state.startEditing()
        drawSomething()
        state.editor.beginStroke(1, ViewerTextPoint(10f, 10f), 1f, 5f)
        state.editor.extendStroke(ViewerTextPoint(50f, 10f))
        state.editor.endStroke()
        val view = checkNotNull(state.viewport)
        val pages = checkNotNull(state.layout)
        assertTrue(pages.visiblePages(view.contentTop, view.contentTop + view.contentHeight).contains(1))

        state.editor.eraseVisible(state.labeledPages())

        assertEquals(setOf(0), state.labeledPages())
        assertTrue(state.editor.addedMarks(0).isEmpty())
        assertEquals(1, state.editor.addedMarks(1).size)
    }

    @Test
    fun aFailedEraseIsTold() {
        state.editor.onFailure("broken")

        assertEquals("broken", (state.editMessage as ViewerEditMessage.EraseFailed).text)
    }

    @Test
    fun aTouchOnAPageGivesItsPointAndTheGapGivesNothing() {
        opened()
        val pages = checkNotNull(state.layout)
        val view = checkNotNull(state.viewport)
        val zoom = view.zoom
        val left = (pages.left(0, view.contentLeft, view.contentWidth) * zoom - view.scrollX).toFloat()
        val gapY = (pages.bottom(0) * zoom - view.scrollY).toFloat() + 1f

        val hit = state.pageHit(left + 10f * zoom, 20f * zoom)
        val gap = state.pageHit(left + 10f * zoom, gapY)
        val beyond = state.pointOn(0, left - 10f * zoom, 20f * zoom)

        assertEquals(0, hit?.first)
        assertEquals(10f, hit!!.second.x, 0.01f)
        assertEquals(20f, hit.second.y, 0.01f)
        assertNull(gap)
        assertEquals(-10f, beyond!!.x, 0.01f)
    }

    @Test
    fun savingWaitsForTheMarksOfAPageWhoseRestoredEditTookASavedPlace() {
        val edge = floatArrayOf(10f, 10f, 40f, 10f)
        val line = ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), edge)
        val gate = CompletableDeferred<ViewerPageMarks>()
        document.marks = gate
        val changed = ViewerMark(0, ViewerMarkKind.PEN, 1, 2f, line)
        val step = ViewerEditSession.Action.Replace(emptySet(), setOf(ViewerEditSession.SavedRef(0, 7, "low")), changed)
        val resume = ViewerResume(null, editing = true, paused = false, panel = null, rowOpen = false, question = null, deleting = null, saving = false)
        state.open(ViewerWait.Reason.OPENING, 0, resume, { ViewerEditJournalRead.Found(ViewerEditRestore(listOf(step), 1, null, true)) }) { document }
        state.onSize(VIEW_WIDTH, VIEW_HEIGHT, SPACING)
        var plan: ViewerEditPlan? = null
        state.editSaver = { chosen ->
            plan = chosen
            ViewerEditSaveResult.Saved { MarkDocument() }
        }

        state.saveEdits()
        assertNull(plan)
        assertEquals(ViewerWait.Reason.SAVING_EDITS, state.waitReason)
        gate.complete(ViewerPageMarks(listOf("low", "high").map { ViewerSavedMark(it, 7, ViewerMarkKind.PEN, 0, 2f, line) }, intArrayOf(7)))

        assertEquals(listOf(null, "high"), plan?.added?.get(0)?.map { it.raised?.id })
        assertEquals(mapOf(7 to setOf("low", "high")), plan?.erased)
    }

    private class MarkDocument : ViewerDocument, ViewerMarkSource {
        var closed = false
        var marks = CompletableDeferred(ViewerPageMarks.NONE)

        override val pageCount = 3

        override suspend fun pageMarks(page: Int, blank: Boolean) = if (page == 0) marks.await() else ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) = Unit

        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { PAGE_WIDTH }, FloatArray(pageCount) { PAGE_HEIGHT })

        override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int) = ViewerRender.Aborted

        override suspend fun renderTiles(tiles: List<ViewerTile>) = ViewerTilesRender.Aborted

        override fun release(image: ViewerImage) = Unit

        override fun trimMemory() = Unit

        override fun close() {
            closed = true
        }

        override suspend fun search(page: Int, query: String) = ViewerTextHits.NONE

        override suspend fun count(page: Int, query: String) = 0

        override fun releaseCount() = Unit

        override suspend fun word(page: Int, point: ViewerTextPoint, tolerance: Float): ViewerTextSpan? = null

        override suspend fun caret(page: Int, point: ViewerTextPoint): ViewerTextCaret? = null

        override suspend fun highlight(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ViewerTextHighlight.NONE

        override suspend fun baselines(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = FloatArray(0)

        override suspend fun copy(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ""

        override suspend fun text(page: Int) = ""
    }

    private companion object {
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
        const val VIEW_WIDTH = 1_080
        const val VIEW_HEIGHT = 2_000
        const val SPACING = 16.0
        val FONT_FILES = mapOf(
            100 to "thin",
            200 to "extralight",
            300 to "light",
            400 to "regular",
            500 to "medium",
            600 to "semibold",
            700 to "bold",
            800 to "extrabold",
            900 to "black"
        )
    }

    private class MemoryStore : ViewerSignatureStore {
        val saved = arrayOfNulls<ViewerSignature>(ViewerSignature.SLOTS)

        override suspend fun read(slot: Int): ViewerSignature? = saved[slot]

        override suspend fun write(slot: Int, signature: ViewerSignature) {
            saved[slot] = signature
        }

        override suspend fun delete(slot: Int) {
            saved[slot] = null
        }
    }
}
