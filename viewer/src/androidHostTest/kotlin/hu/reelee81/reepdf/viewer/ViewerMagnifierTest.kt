package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ViewerMagnifierTest {
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
    private val state = ViewerState("test.pdf", true, scope)
    private val selection = state.selection
    private val editor = state.editor
    private val magnifier = ViewerMagnifier(state, { LENS }, REACH, TALLEST_LINE)
    private val text = FakeTextDocument(3).apply {
        words = { _, _ -> uprightWord(ViewerTextPoint(100f, UPPER), ViewerTextPoint(160f, UPPER), floatArrayOf(100f, UPPER - 5f, 160f, UPPER + 5f)) }
        carets = { _, finger ->
            val letter = (finger.x / 10).roundToInt() * 10f
            ViewerTextPoint(letter.coerceIn(100f, LINE_END), if (finger.y < 320f) UPPER else LOWER)
        }
    }
    private var time = 0L

    @Before
    fun setUp() {
        state.open(ViewerWait.Reason.OPENING, 0) { Page(text) }
        state.onSize(1_080, 2_000, 16.0)
        editor.textFonts = ViewerTextFonts { File("../app/src/main/res/font/roboto_regular.ttf").readBytes() }
        scope.launch { magnifier.follow() }
    }

    @After
    fun tearDown() {
        state.close()
        scope.cancel()
    }

    @Test
    fun theGlassComesWithTheFingerAndGoesWithIt() {
        selection.selectWord(0, ViewerTextPoint(120f, UPPER), 3f)
        applied()
        assertTrue(magnifier.center().isUnspecified)

        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        applied()
        assertCenter(100f, UPPER)

        selection.endDrag()
        applied()
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun theOtherHandleHasItsGlassAtItsOwnEndAtOnce() {
        shown(ViewerSelection.Handle.END)
        finger(200f, LOWER)
        selection.endDrag()
        applied()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        applied()
        val held = checkNotNull(state.heldText()).center
        assertEquals(100f, held.x, 0.01f)
        assertAt(held)
    }

    @Test
    fun theGlassStandsAboveTheLineAndStaysOnTheScreen() {
        val screen = Rect(0f, -240f, 1_080f, 2_000f)
        assertPlace(262, 718, Offset(399.5f, 899.5f), screen)
        assertPlace(0, 718, Offset(20f, 899.5f), screen)
        assertPlace(805, 718, Offset(1_075f, 899.5f), screen)
        assertPlace(262, -240, Offset(399.5f, -100f), screen)
        assertPlace(0, 0, Offset(50f, 60f), Rect(0f, 0f, 200f, 100f))
    }

    @Test
    fun theGlassShowsTheTextAroundItsCenterAndNothingFromBesideTheView() {
        assertSource(Rect(290f, 847.2f, 510f, 952.8f), Offset(400f, 900f))
        assertSource(Rect(0f, 847.2f, 220f, 952.8f), Offset(30f, 900f))
        assertSource(Rect(860f, 847.2f, 1_080f, 952.8f), Offset(1_070f, 900f))
        assertEquals(20f, LENS.source(Offset(20f, 900f), 100f).center.x, 0.01f)
    }

    @Test
    fun onlyTheLinesInTheMagnifiedAreaAreDrawn() {
        val text = ViewerMarkText.upright("one\ntwo\nthree", 400, 10f, 40f, 60f)
        fun rows(area: Rect) = (0..2).filter { ViewerTypedFrame.lineShown(text, it, 2f, 5f, 7f, 2f, area) }
        val second = 7f + (60f + ViewerMarkText.LINE_HEIGHT * 15f) * 2f
        assertEquals(listOf(0, 1, 2), rows(Rect(0f, 0f, 1_000f, 1_000f)))
        assertEquals(listOf(1), rows(Rect(85f, second - 2f, 125f, second + 2f)))
        assertTrue(rows(Rect(400f, second - 2f, 500f, second + 2f)).isEmpty())
    }

    @Test
    fun onTurnedTextTheGlassIsThereAtOnceAndStandsAboveTheFingerToo() {
        val lifts = mapOf(0 to (0f to 0f), 90 to (HANDLE / 2 to 0f), 180 to (HANDLE / 2 + 9.08f to HANDLE / 2 + 9.08f), 270 to (0f to HANDLE / 2))
        for (turned in TurnedText.all() + TurnedText.all(isBackwards = true)) {
            text.turned = turned
            for ((kind, ahead) in listOf(turned.behindHandle to TurnedText.WORD_START, turned.aheadHandle to TurnedText.WORD_END)) {
                selection.selectWord(0, turned.at(0f), 3f)
                val grab = checkNotNull(ViewerSelectionHandles.grab(state, kind))
                val lift = ViewerSelectionHandles.lift(grab.place, grab.line(), HANDLE / 2)
                assertTrue(selection.beginDrag(kind, lift / checkNotNull(state.viewport).zoom))
                applied()
                assertAt(turned.at(ahead))
                assertEquals(lift, magnifier.lift(), 0.01f)
                assertEquals(ViewerTextPoint(turned.along.x, turned.along.y), checkNotNull(state.heldText()).along)
                selection.dragTo(0, turned.at(ahead + 5f))
                applied()
                assertAt(turned.at(ahead + 5f))
                assertEquals(lift, magnifier.lift(), 0.01f)
                lifts[turned.degrees]?.let { (behind, beyond) -> assertEquals(if (kind == turned.behindHandle) behind else beyond, lift, 0.1f) }
                selection.endDrag()
                assertEquals(lift, magnifier.lift(), 0.01f)
                applied()
                assertTrue(magnifier.center().isUnspecified)
            }
        }
    }

    @Test
    fun aRaisedGlassStaysOnTheScreen() {
        val screen = Rect(0f, -240f, 1_080f, 2_000f)
        assertEquals(LENS.place(Offset(400f, 860f), screen), LENS.place(Offset(400f, 900f), screen, 40f))
        assertEquals(-240, LENS.place(Offset(400f, 0f), screen, 400f).y)
    }

    @Test
    fun theMenuLeavesRoomWhereTheHandlesHang() {
        for ((degrees, above, below) in listOf(Triple(0, 0f, HANDLE), Triple(90, HANDLE, HANDLE), Triple(180, HANDLE, 0f), Triple(270, HANDLE, HANDLE))) {
            text.turned = TurnedText.all().first { it.degrees == degrees }
            selection.selectWord(0, ViewerTextPoint(300f, 400f), 3f)
            assertReach(above, below)
        }
        selection.onVisible(2..2)
        assertNull(selection.startHandle())
        assertReach(0f, HANDLE)

        box("one two")
        assertReach(0f, 0f)
        editor.placeCaret(0, middle(5))
        assertReach(0f, HANDLE)
        editor.selectAllTyped()
        assertReach(0f, HANDLE)
    }

    @Test
    fun aHandleTakenAgainAtOnceHasItsGlassAgain() {
        shown(ViewerSelection.Handle.END)
        selection.endDrag()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        applied()
        assertCenter(160f, UPPER)
    }

    @Test
    fun theWindowsStandWhereThePageDrawsTheHandles() {
        hold(ViewerSelection.Handle.END)
        for (kind in SELECTION_HANDLES) {
            val drawn = checkNotNull(selection.handleOf(kind)?.let(state::handlePoint))
            assertAnchor(drawn, kind)
        }
        val start = HandleWindowPosition(80f) { upright(Offset(100.6f, 50.4f), ViewerSelection.Handle.START) }
        val end = HandleWindowPosition(80f) { upright(Offset(100.6f, 50.4f), ViewerSelection.Handle.END) }
        val caret = HandleWindowPosition(80f) { upright(Offset(100.6f, 50.4f), ViewerSelection.Handle.CARET) }
        assertEquals(IntOffset(20, 50), start.corner())
        assertEquals(IntOffset(100, 50), end.corner())
        assertEquals(IntOffset(60, 50), caret.corner())
        assertNull(state.handleAnchor(ViewerSelection.Handle.CARET))

        box("one two")
        assertNull(state.handleAnchor(ViewerSelection.Handle.START))
        editor.selectText(0, middle(5))
        assertAnchor(checkNotNull(state.typedCaretLine(4)).second, ViewerSelection.Handle.START)
        assertAnchor(checkNotNull(state.typedCaretLine(7)).second, ViewerSelection.Handle.END)
        editor.placeCaret(0, middle(5))
        assertAnchor(checkNotNull(state.typedCaretLine(5)).second, ViewerSelection.Handle.CARET)
        assertNull(state.handleAnchor(ViewerSelection.Handle.END))
    }

    @Test
    fun onlyAHandleThatHangsOverTheKeyboardNeedsAWindowAtRest() {
        selection.selectWord(0, ViewerTextPoint(120f, UPPER), 3f)
        assertCoveredByTheKeyboardOnly()

        box("one two")
        assertFalse(state.isHandleCovered(ViewerSelection.Handle.END, HANDLE / 2))
        editor.selectAllTyped()
        assertCoveredByTheKeyboardOnly()
        editor.tapSwatch()
        assertCovered(false)
        editor.closePanel()
        assertCovered(true)
        editor.question = ViewerEditQuestion.ERASE_ALL
        assertCovered(false)
        editor.question = null

        state.setUncoveredHeight(0)
        editor.placeCaret(0, middle(5))
        assertCoveredByTheKeyboardOnly(CARET_HANDLE)
        assertFalse(state.isHandleCovered(ViewerSelection.Handle.END, HANDLE / 2))
    }

    @Test
    fun aWindowWithoutAHandleStaysWhereItWas() {
        var anchor: Offset? = Offset(40f, 60f)
        val position = HandleWindowPosition(80f) { anchor?.let { upright(it, ViewerSelection.Handle.END) } }
        assertEquals(IntOffset(40, 60), position.corner())
        anchor = null
        assertEquals(IntOffset(40, 60), position.corner())
    }

    @Test
    fun theGlassFollowsTheFingerOnlyAsFarAsTheHeldLetter() {
        shown(ViewerSelection.Handle.END)
        finger(203f, UPPER)
        assertCenter(203f, UPPER)
        finger(LINE_END + 20f, UPPER)
        assertCenter(LINE_END + HALF_LINE, UPPER)
    }

    @Test
    fun aFingerFarBesideTheTextNeedsNoGlass() {
        shown(ViewerSelection.Handle.END)
        finger(LINE_END + 100f, UPPER)
        assertTrue(magnifier.center().isUnspecified)
        finger(LINE_END, UPPER)
        assertCenter(LINE_END, UPPER)
    }

    @Test
    fun theGlassGlidesToAnotherLineAndJumpsAlongTheSameOne() {
        shown(ViewerSelection.Handle.END)
        finger(200f, LOWER)
        assertEquals(LOWER, checkNotNull(state.heldText()).center.y, 0f)
        frames(2)
        val between = magnifier.center().y
        assertTrue(between > screen(200f, UPPER).y && between < screen(200f, LOWER).y)
        frames(60)
        assertCenter(200f, LOWER)
        finger(300f, LOWER)
        assertCenter(300f, LOWER)
    }

    @Test
    fun onATiltedOrTurnedLineTheGlassStaysUnderTheFingerToo() {
        for (along in listOf(ViewerTextPoint(0.99985f, 0.01745f), ViewerTextPoint(0.8f, -0.6f), ViewerTextPoint(0f, 1f), ViewerTextPoint(0f, -1f))) {
            val across = ViewerTextPoint(-along.y, along.x)
            text.caretLines = { uprightCaret(it).copy(along = along) }
            text.carets = { _, finger ->
                val off = (finger.x - 300f) * across.x + (finger.y - UPPER) * across.y
                ViewerTextPoint(finger.x - across.x * off, finger.y - across.y * off)
            }
            shown(ViewerSelection.Handle.END)
            finger(300f, UPPER)
            frames(60)
            for (step in 1..20) {
                val x = 300f + along.x * step * 6f
                val y = UPPER + along.y * step * 6f
                finger(x + across.x * 3f, y + across.y * 3f)
                assertCenter(x, y)
            }
        }
    }

    @Test
    fun fromATiltedLineTheGlassGlidesToTheNextOne() {
        val along = ViewerTextPoint(0.8f, 0.6f)
        text.caretLines = { uprightCaret(it).copy(along = along) }
        text.carets = { _, finger -> finger }
        shown(ViewerSelection.Handle.END)
        finger(300f, UPPER)
        frames(60)
        finger(291f, UPPER + 12f)
        frames(2)
        val between = magnifier.center().y
        assertTrue(between > screen(300f, UPPER).y && between < screen(291f, UPPER + 12f).y)
        frames(60)
        assertCenter(291f, UPPER + 12f)
    }

    @Test
    fun theHeightOfTheLineDecidesNotTheLengthOfTheSelection() {
        text.words = { _, _ -> uprightWord(ViewerTextPoint(305f, 500f), ViewerTextPoint(305f, 300f), floatArrayOf(300f, 300f, 310f, 500f)) }
        text.caretLines = { uprightCaret(it).copy(along = ViewerTextPoint(0f, -1f)) }
        text.carets = { _, finger -> ViewerTextPoint(305f, finger.y) }
        shown(ViewerSelection.Handle.END)
        finger(320f, 280f)
        assertCenter(305f, 280f)
        text.caretLines = { uprightCaret(it).copy(along = ViewerTextPoint(0f, -1f), lineHeight = 60f) }
        finger(320f, 270f)
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun theGlassLooksAtTheLineWhereverThePointForTheDocumentLies() {
        text.caretLines = { uprightCaret(it).copy(point = it.copy(y = it.y + 4f)) }
        shown(ViewerSelection.Handle.END)
        finger(200f, UPPER)
        assertEquals(ViewerSelection.Anchor(0, ViewerTextPoint(200f, UPPER + 4f)), selection.last)
        assertCenter(200f, UPPER)
    }

    @Test
    fun aHandlePulledOverTheOtherEndIsStillTheOneMagnified() {
        shown(ViewerSelection.Handle.START)
        finger(300f, UPPER)
        assertCenter(300f, UPPER)
    }

    @Test
    fun textTallerThanTheGlassAndTextOutOfSightAreNotMagnified() {
        shown(ViewerSelection.Handle.END)
        val at = screen(160f, UPPER)
        state.zoomBy(5f, at.x.toDouble(), at.y.toDouble())
        applied()
        assertTrue(magnifier.center().isUnspecified)

        state.zoomBy(0.2f, at.x.toDouble(), at.y.toDouble())
        applied()
        assertFalse(magnifier.center().isUnspecified)
        state.scrollBy(0.0, 700.0)
        applied()
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun aPageWithoutTextUnderTheFingerHasNothingToMagnify() {
        shown(ViewerSelection.Handle.END)
        text.carets = { _, _ -> null }
        finger(200f, UPPER)
        assertNull(state.heldText())
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun aPlaceThatArrivesAfterTheReleaseBringsNoGlass() {
        shown(ViewerSelection.Handle.END)
        text.caretGated = true
        finger(200f, UPPER)
        selection.endDrag()
        text.openGate()
        applied()
        assertNull(state.heldText())
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun theHandlesOfTheTextBoxAreMagnifiedOnTheirOwnLine() {
        box("one two\nthree four five")
        editor.selectText(0, middle(9))
        editor.endSelecting()
        editor.beginHandleDrag(ViewerSelection.Handle.START)
        applied()
        assertAt(middle(8))

        editor.dragSelection(0, middle(1))
        applied()
        frames(60)
        assertAt(middle(1))
        editor.dragSelection(0, middle(20))
        applied()
        frames(60)
        assertAt(middle(20))

        editor.endSelecting()
        applied()
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun besideALineOfTheTextBoxTheGlassStopsAtTheEndOfTheLine() {
        box("one two\nthree four five")
        editor.selectText(0, middle(1))
        editor.endSelecting()
        editor.beginHandleDrag(ViewerSelection.Handle.END)
        applied()
        val end = middle(7)
        editor.dragSelection(0, end.copy(x = end.x + 20f))
        applied()
        assertAt(end)
        editor.dragSelection(0, end.copy(x = end.x + 100f))
        applied()
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun inATurnedTextBoxTheGlassStaysUnderTheFingerToo() {
        box("one two three")
        val open = checkNotNull(editor.typing)
        val upright = checkNotNull(open.mark.text)
        for (turn in listOf(floatArrayOf(0f, 1f, 1f, 0f, 300f, 300f), floatArrayOf(0.8f, 0.6f, 0.6f, -0.8f, 300f, 300f))) {
            val font = checkNotNull(editor.textFonts).font(upright.weight)
            val turned = ViewerMarkText(upright.text, upright.weight, upright.size, turn)
            val start = ViewerTypedLayout.heldText(font, 0, turned, 0, null)
            for (index in 1..upright.text.length) {
                val held = ViewerTypedLayout.heldText(font, 0, turned, index, null)
                assertTrue(held.isOnItsLine(Offset(start.center.x, start.center.y)))
                assertFalse(held.isOnItsLine(Offset(start.center.x + turn[1] * 5f, start.center.y - turn[0] * 5f)))
            }
        }
    }

    @Test
    fun aLongPressInTheTextBoxIsMagnifiedWhereTheFingerIs() {
        box("one two three")
        val press = middle(5)
        editor.selectText(0, press)
        applied()
        assertAt(press)
    }

    @Test
    fun theDropUnderTheCaretIsMagnifiedToo() {
        box("one two\nthree four five")
        editor.placeCaret(0, middle(12))
        applied()
        assertTrue(magnifier.center().isUnspecified)

        editor.beginHandleDrag(ViewerSelection.Handle.CARET)
        applied()
        assertAt(middle(12))
        editor.dragSelection(0, middle(2))
        applied()
        frames(60)
        assertAt(middle(2))
        assertAnchor(checkNotNull(state.typedCaretLine(2)).second, ViewerSelection.Handle.CARET)

        editor.endSelecting()
        applied()
        assertTrue(magnifier.center().isUnspecified)
    }

    @Test
    fun aHeldLongPressBesideTheWordsShowsTheGlassButTheDropOnlyAfterTheRelease() {
        box("one two")
        editor.selectText(0, middle(7).let { it.copy(x = it.x + 3f) })
        applied()
        assertAt(middle(7))
        assertNull(state.handleAnchor(ViewerSelection.Handle.CARET))
        editor.endSelecting()
        assertAnchor(checkNotNull(state.typedCaretLine(7)).second, ViewerSelection.Handle.CARET)
    }

    @Test
    fun anEmptyTextBoxHasNothingToMagnify() {
        box("")
        editor.selectText(0, ViewerTextPoint(60f, 100f))
        assertTrue(editor.holdsSelection)
        assertNull(state.heldText())
    }

    private fun hold(handle: ViewerSelection.Handle) {
        selection.selectWord(0, ViewerTextPoint(120f, UPPER), 3f)
        assertTrue(selection.beginDrag(handle))
        applied()
    }

    private fun shown(handle: ViewerSelection.Handle) {
        selection.endDrag()
        hold(handle)
    }

    private fun finger(x: Float, y: Float) {
        selection.dragTo(0, ViewerTextPoint(x, y))
        applied()
    }

    private fun box(words: String) {
        state.startEditing()
        editor.selectTool(ViewerEditTool.TEXT)
        editor.tapText(0, ViewerTextPoint(50f, 100f), PAGE_WIDTH, PAGE_HEIGHT, 2f)
        editor.typeText(words, words.length)
    }

    private fun middle(index: Int): ViewerTextPoint {
        val mark = checkNotNull(editor.typing?.mark?.text)
        val (top, bottom) = ViewerTypedLayout.caretLine(checkNotNull(editor.textFonts).font(mark.weight), mark, index)
        return ViewerTextPoint(top.x, (top.y + bottom.y) / 2)
    }

    private fun assertReach(above: Float, below: Float) {
        val reach = state.handleReach(HANDLE / 2)
        assertEquals(above, reach.above, 0.01f)
        assertEquals(below, reach.below, 0.01f)
    }

    private fun assertCoveredByTheKeyboardOnly(kinds: Set<ViewerSelection.Handle> = SELECTION_HANDLES) {
        val line = checkNotNull(state.handleAnchor(kinds.last())).y
        for ((top, covered) in listOf(0f to false, line + HANDLE + 2f to false, line + HANDLE - 2f to true, line - 2f to false, line + 2f to true)) {
            state.setUncoveredHeight(top.roundToInt())
            assertEquals(line, checkNotNull(state.handleAnchor(kinds.last())).y, 0f)
            assertCovered(covered, kinds)
        }
    }

    private fun assertCovered(expected: Boolean, kinds: Set<ViewerSelection.Handle> = SELECTION_HANDLES) =
        kinds.forEach { assertEquals(expected, state.isHandleCovered(it, HANDLE / 2)) }

    private fun applied() = Snapshot.sendApplyNotifications()

    private fun frames(count: Int) = repeat(count) {
        time += 16_000_000L
        clock.sendFrame(time)
        applied()
    }

    private fun screen(x: Float, y: Float): Offset = checkNotNull(state.screenRect(0, Rect(x, y, x, y))).topLeft

    private fun assertAnchor(expected: Offset, kind: ViewerSelection.Handle) = assertEquals(expected, checkNotNull(state.handleAnchor(kind)))

    private fun assertAt(point: ViewerTextPoint) = assertCenter(point.x, point.y)

    private fun assertPlace(left: Int, top: Int, center: Offset, screen: Rect) = assertEquals(IntOffset(left, top), LENS.place(center, screen))

    private fun assertSource(expected: Rect, center: Offset) {
        val actual = LENS.source(center, 1_080f)
        assertEquals(expected.left, actual.left, 0.01f)
        assertEquals(expected.top, actual.top, 0.01f)
        assertEquals(expected.right, actual.right, 0.01f)
        assertEquals(expected.bottom, actual.bottom, 0.01f)
    }

    private fun assertCenter(x: Float, y: Float) {
        val wanted = screen(x, y)
        val center = magnifier.center()
        assertEquals(wanted.x, center.x, 0.1f)
        assertEquals(wanted.y, center.y, 0.1f)
    }

    private class Page(text: FakeTextDocument) : ViewerDocument by text, ViewerMarkSource {
        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { PAGE_WIDTH }, FloatArray(pageCount) { PAGE_HEIGHT })

        override suspend fun pageMarks(page: Int, blank: Boolean) = ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) = Unit
    }

    private companion object {
        val LENS = ViewerLens.standard(Density(2.75f), 5.5f)
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
        const val REACH = 100f
        const val TALLEST_LINE = 76f
        const val UPPER = 300f
        const val LOWER = 340f
        const val LINE_END = 400f
        const val HALF_LINE = 5f
        const val HANDLE = 48f
    }
}
