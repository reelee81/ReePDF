package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.snapshots.Snapshot
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerSelectionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val selection = ViewerSelection(scope)
    private val word = uprightWord(ViewerTextPoint(10f, 25f), ViewerTextPoint(50f, 25f), floatArrayOf(10f, 20f, 50f, 30f))

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun document(pageCount: Int = 10, wordPage: Int = 2) = FakeTextDocument(pageCount).apply {
        words = { page, _ -> if (page == wordPage) word else null }
    }.also(selection::attach)

    private fun waitingDocument() = document().apply {
        carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        caretGated = true
    }

    private fun drag(handle: ViewerSelection.Handle, vararg places: Pair<Int, Float>) {
        assertTrue(selection.beginDrag(handle))
        for ((page, x) in places) selection.dragTo(page, ViewerTextPoint(x, 30f))
        selection.endDrag()
    }

    private fun drag(handle: ViewerSelection.Handle, place: ViewerTextPoint, page: Int = 2) {
        assertTrue(selection.beginDrag(handle))
        selection.dragTo(page, place)
        selection.endDrag()
    }

    private fun shownLines(isBackwards: Boolean): TextLines {
        val lines = TextLines(isBackwards)
        show(lines)
        selection.selectWord(2, lines.place(1, 6), 3f)
        assertLetters(lines, 45, 49)
        return lines
    }

    private fun show(lines: TextLines) {
        document().lines = lines
        selection.onVisible(0..3)
    }

    private fun wordOn(lines: TextLines): FakeTextDocument {
        val doc = document()
        doc.lines = lines
        selection.onVisible(0..4)
        selection.selectWord(2, lines.place(1, 6), 3f)
        return doc
    }

    private fun assertLetters(lines: TextLines, low: Int, high: Int, message: String = "") =
        assertEquals(message, listOf(low, high), listOf(selection.first, selection.last).map { lines.index(checkNotNull(it?.point)) }.sorted())

    private fun assertStands(place: ViewerTextPoint, isAhead: Boolean, handle: ViewerTextHandle?) {
        checkNotNull(handle)
        assertEquals(place.copy(y = place.y + LINE_HEIGHT / 2), ViewerTextPoint(handle.x, handle.y))
        assertEquals(isAhead, handle.isAhead)
    }

    private fun assertHandlesOn(start: Int?, end: Int?) = assertEquals(listOf(start, end), listOf(selection.startHandle(), selection.endHandle()).map { it?.page })

    private fun FakeTextDocument.holdHighlights(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { highlightGate = it }

    private fun assertHandlesAt(start: Float, end: Float) =
        assertEquals(listOf(start, end), listOf(selection.startHandle(), selection.endHandle()).map { checkNotNull(it).x })

    private fun assertEnds(first: Float, last: Float) =
        assertEquals(listOf(first, last), listOf(selection.first, selection.last).map { checkNotNull(it?.point).x })

    private fun assertHandle(page: Int, x: Float, y: Float, handle: ViewerTextHandle?) {
        assertNotNull(handle)
        assertEquals(listOf(page.toFloat(), x, y, LINE_HEIGHT), listOf(handle!!.page.toFloat(), handle.x, handle.y, handle.lineHeight))
    }

    @Test
    fun aLongPressOnTextSelectsTheWordWithItsHandles() {
        val doc = document()
        selection.onVisible(0..3)

        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)

        assertTrue(selection.isActive)
        assertEquals(ViewerSelection.Anchor(2, word.from), selection.first)
        assertEquals(ViewerSelection.Anchor(2, word.to), selection.last)
        assertArrayEquals(word.highlight.rectangles, selection.rectanglesOf(2), 0f)
        assertEquals(listOf("word 2"), doc.calls)
        assertHandle(2, 10f, 30f, selection.startHandle())
        assertHandle(2, 50f, 30f, selection.endHandle())
    }

    @Test
    fun aLongPressBesideTheTextKeepsTheSelectionAsItWas() {
        document()
        selection.onVisible(0..3)

        selection.selectWord(1, ViewerTextPoint(20f, 25f), 3f)
        assertFalse(selection.isActive)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.selectWord(1, ViewerTextPoint(20f, 25f), 3f)

        assertEquals(ViewerSelection.Anchor(2, word.from), selection.first)
    }

    @Test
    fun aSelectionOverSeveralPagesAsksEachVisiblePageForItsPart() {
        val doc = document()
        selection.onVisible(2..5)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.calls.clear()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(4, ViewerTextPoint(70f, 40f))

        assertEquals(listOf("highlight 2 10.0,25.0 null", "highlight 3 null null", "highlight 4 null 70.0,40.0"), doc.calls)
        assertEquals(2..4, selection.pages)
        assertHandle(2, 10f, 20f, selection.startHandle())
        assertHandle(4, 70f, 20f, selection.endHandle())

        doc.calls.clear()
        selection.dragTo(1, ViewerTextPoint(5f, 5f))

        assertEquals(listOf("highlight 2 null 10.0,25.0", "highlight 1 5.0,5.0 null"), doc.calls)
        assertEquals(1..2, selection.pages)
        assertNull(selection.startHandle())
        assertHandle(2, 10f, 20f, selection.endHandle())
        assertNull(selection.rectanglesOf(3))
        assertNull(selection.rectanglesOf(4))
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        selection.endDrag()
        assertNull(selection.dragged)
    }

    @Test
    fun draggingTheStartHandleKeepsTheEndOfTheWordFixed() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.calls.clear()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        assertEquals(ViewerSelection.Handle.START, selection.dragged)
        selection.dragTo(2, ViewerTextPoint(80f, 25f))

        assertEquals(listOf("highlight 2 50.0,25.0 80.0,25.0"), doc.calls)
    }

    @Test
    fun theStartLeftAtTheEndOfALineStaysThereWhenTheOtherHandleIsDragged() {
        val lines = shownLines(isBackwards = false)
        drag(ViewerSelection.Handle.START, lines.place(0, 40))
        assertLetters(lines, 40, 49)
        assertStands(lines.place(1, 0), isAhead = false, selection.startHandle())

        drag(ViewerSelection.Handle.END, lines.place(1, 12))
        assertLetters(lines, 40, 52)
        drag(ViewerSelection.Handle.START, lines.place(1, 3))
        assertLetters(lines, 43, 52)
    }

    @Test
    fun aWordWrittenBackwardsBeginsAtItsRightSide() {
        val lines = shownLines(isBackwards = true)
        assertStands(lines.place(1, 5), isAhead = true, selection.startHandle())
        assertStands(lines.place(1, 9), isAhead = false, selection.endHandle())

        for ((handle, finger, ends) in listOf(Triple(ViewerSelection.Handle.END, 11, 45 to 51), Triple(ViewerSelection.Handle.START, 2, 42 to 49))) {
            selection.selectWord(2, lines.place(1, 6), 3f)
            assertTrue(selection.beginDrag(handle))
            assertEquals(lines.place(1, if (handle == ViewerSelection.Handle.END) 9 else 5), checkNotNull(selection.heldText()).center)
            selection.dragTo(2, lines.place(1, finger))
            selection.endDrag()
            assertLetters(lines, ends.first, ends.second)
        }
    }

    @Test
    fun aWordFoundFromItsEndToItsBeginningIsHeldByTheSameEnds() {
        val doc = document()
        doc.words = { _, _ -> ViewerTextSpan(word.to, word.from, word.highlight) }
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        for ((handle, finger, ends) in listOf(Triple(ViewerSelection.Handle.START, 5f, 5f to 50f), Triple(ViewerSelection.Handle.END, 70f, 10f to 70f))) {
            doc.calls.clear()
            selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
            assertEquals(listOf("word 2"), doc.calls)
            drag(handle, 2 to finger)
            assertHandlesAt(ends.first, ends.second)
        }
    }

    @Test
    fun eitherEndOfAWordCanBePulledOverTheOtherOne() {
        for (isBackwards in listOf(false, true)) {
            val lines = shownLines(isBackwards)
            drag(ViewerSelection.Handle.START, lines.place(1, 17))
            assertLetters(lines, 49, 57)
            drag(ViewerSelection.Handle.END, lines.place(1, 20))
            assertLetters(lines, 49, 60)

            selection.selectWord(2, lines.place(1, 6), 3f)
            drag(ViewerSelection.Handle.END, lines.place(0, 20))
            assertLetters(lines, 20, 45)
            drag(ViewerSelection.Handle.START, lines.place(0, 10))
            assertLetters(lines, 10, 45)
        }
    }

    @Test
    fun aWordIsHeldAtThePlacesOfTheTextNotWhereItIsDrawn() {
        val lines = TextLines(isBackwards = false)
        val (from, to) = lines.place(0, 40) to lines.place(1, 9)
        document().words = { _, _ -> ViewerTextSpan(from, to, lines.highlight(from, to)) }
        selection.onVisible(0..3)

        selection.selectWord(2, lines.place(1, 6), 3f)

        assertStands(lines.place(1, 0), isAhead = false, selection.startHandle())
        assertEquals(listOf(from, to).map { ViewerSelection.Anchor(2, it) }, listOf(selection.first, selection.last))
    }

    @Test
    fun overSeveralLinesWrittenBackwardsTheHandlesStandWhereTheTextBeginsAndEnds() {
        val lines = shownLines(isBackwards = true)
        drag(ViewerSelection.Handle.END, lines.place(2, 20))
        assertLetters(lines, 45, 100)
        assertStands(lines.place(1, 5), isAhead = true, selection.startHandle())
        assertStands(lines.place(2, 20), isAhead = false, selection.endHandle())

        drag(ViewerSelection.Handle.END, lines.place(2, 18))
        assertLetters(lines, 45, 98)
        drag(ViewerSelection.Handle.START, lines.place(0, 30))
        assertLetters(lines, 30, 98)

        drag(ViewerSelection.Handle.END, lines.place(0, 12), page = 3)
        assertStands(lines.place(0, 30), isAhead = true, selection.startHandle())
        assertStands(lines.place(0, 12), isAhead = false, selection.endHandle())
        assertEquals(listOf(2, 3), listOf(selection.startHandle(), selection.endHandle()).map { checkNotNull(it).page })
    }

    @Test
    fun onlyTheHeldEndMovesWhereverTheTwoEndsStand() {
        for (isBackwards in listOf(false, true)) {
            val lines = shownLines(isBackwards)
            val random = Random(11)
            var low = 45
            var high = 49
            repeat(600) { step ->
                val handle = if (random.nextBoolean()) ViewerSelection.Handle.START else ViewerSelection.Handle.END
                val letter = if (random.nextInt(3) > 0) random.nextInt(41) else if (random.nextBoolean()) 0 else 40
                val finger = lines.place(random.nextInt(3), letter)
                val fixed = if (handle == ViewerSelection.Handle.START) high else low
                val moved = lines.index(finger)
                if (moved == fixed) return@repeat
                drag(handle, finger)
                low = minOf(fixed, moved)
                high = maxOf(fixed, moved)
                assertLetters(lines, low, high, "$isBackwards $step")
                assertStands(lines.place(low / 40, low % 40), isBackwards, selection.startHandle())
                assertStands(lines.place((high - 1) / 40, (high - 1) % 40 + 1), !isBackwards, selection.endHandle())
            }
        }
    }

    @Test
    fun afterSelectAllEitherHandleLeavesTheOtherEndWhereItIs() {
        for (isBackwards in listOf(false, true)) {
            val lines = shownLines(isBackwards)
            for ((handle, letters) in listOf(ViewerSelection.Handle.START to (57 to 120), ViewerSelection.Handle.END to (0 to 57))) {
                selection.selectAll(2)
                drag(handle, lines.place(1, 17))
                assertLetters(lines, letters.first, letters.second)
                drag(handle, lines.place(0, 40))
                assertLetters(lines, if (handle == ViewerSelection.Handle.START) 40 else 0, if (handle == ViewerSelection.Handle.START) 120 else 40)
            }
        }
    }

    @Test
    fun afterSelectAllTheHandlesKnowTheirEndsWhereverThePageBeginsAndEnds() {
        for (isBackwards in listOf(false, true)) {
            val late = TextLines(isBackwards, first = 1 to 17)
            show(late)
            selection.selectAll(2)
            drag(ViewerSelection.Handle.END, late.place(0, 17))
            assertLetters(late, 17, 57)
            drag(ViewerSelection.Handle.START, late.place(0, 30))
            assertLetters(late, 30, 57)
            drag(ViewerSelection.Handle.END, late.place(2, 10))
            assertLetters(late, 30, 90)

            val early = TextLines(isBackwards, last = 1 to 17)
            show(early)
            selection.selectAll(2)
            drag(ViewerSelection.Handle.START, early.place(2, 10))
            assertLetters(early, 57, 90)
            drag(ViewerSelection.Handle.START, early.place(2, 5))
            assertLetters(early, 85, 90)
        }
    }

    @Test
    fun afterSelectAllTheOtherEndKeepsThePlaceTheDocumentGaveIt() {
        val lines = TextLines(isBackwards = false, first = 0 to 40, last = 2 to 0)
        show(lines)
        for ((handle, place) in listOf(ViewerSelection.Handle.END to lines.place(0, 40), ViewerSelection.Handle.START to lines.place(2, 0))) {
            selection.selectAll(2)
            assertStands(lines.place(1, 0), isAhead = false, selection.startHandle())
            assertStands(lines.place(1, 40), isAhead = true, selection.endHandle())
            drag(handle, lines.place(1, 12))
            assertEquals(ViewerSelection.Anchor(2, place), selection.first)
        }
    }

    @Test
    fun theEndThatStaysKeepsItsOwnPlaceInTheText() {
        val doc = waitingDocument()
        doc.caretGated = false
        drag(ViewerSelection.Handle.END, 2 to 70f)
        doc.calls.clear()
        drag(ViewerSelection.Handle.START, 2 to 30f)
        drag(ViewerSelection.Handle.END, 2 to 60f)

        assertEquals(listOf("highlight 2 70.0,25.0 30.0,25.0", "highlight 2 30.0,25.0 60.0,25.0"), doc.calls)
    }

    @Test
    fun draggingKeepsTheTextPositionTheDocumentGivesForTheFinger() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x + 1f, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.calls.clear()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(70f, 32f))

        assertEquals(listOf("caret 2 70.0,32.0"), doc.caretCalls)
        assertEquals(ViewerSelection.Anchor(2, ViewerTextPoint(71f, 25f)), selection.last)
        assertEquals(listOf("highlight 2 10.0,25.0 71.0,25.0"), doc.calls)
    }

    @Test
    fun whileTheDocumentIsBusyOnlyTheNewestFingerPointWaitsForItsTurn() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.caretGated = true
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))

        selection.dragTo(2, ViewerTextPoint(60f, 30f))
        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        selection.dragTo(2, ViewerTextPoint(80f, 30f))
        doc.openGate()

        assertEquals(ViewerSelection.Anchor(2, ViewerTextPoint(60f, 25f)), selection.last)
        assertEquals(listOf("caret 2 60.0,30.0", "caret 2 80.0,30.0"), doc.caretCalls)

        doc.openGate()

        assertEquals(ViewerSelection.Anchor(2, ViewerTextPoint(80f, 25f)), selection.last)
        assertEquals(0, doc.waiting)
    }

    @Test
    fun theLastFingerPointStillCountsAfterTheHandleIsReleased() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.caretGated = true
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))

        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        selection.endDrag()
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        doc.openGate()

        assertNull(selection.dragged)
        assertEquals(ViewerSelection.Anchor(2, ViewerTextPoint(70f, 25f)), selection.last)
    }

    @Test
    fun theOtherHandleTakenWhileTheFirstStillWaitsForItsPlaceKeepsThatPlace() {
        val doc = waitingDocument()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        selection.dragTo(2, ViewerTextPoint(90f, 30f))
        selection.endDrag()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        assertEquals(10f, checkNotNull(selection.heldText()).center.x, 0f)
        doc.openGate()
        assertEnds(10f, 70f)
        assertEquals(10f, checkNotNull(selection.heldText()).center.x, 0f)
        selection.dragTo(2, ViewerTextPoint(30f, 30f))
        doc.openGate()
        assertEnds(10f, 90f)
        doc.openGate()
        assertEnds(90f, 30f)
        assertEquals(30f, checkNotNull(selection.heldText()).center.x, 0f)

        selection.endDrag()
        assertNull(selection.dragged)
        assertEquals(0, doc.waiting)
    }

    @Test
    fun noPlaceIsLostWhenBothEndsAreMovedBeforeTheFirstOneArrives() {
        val doc = waitingDocument()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        for (x in listOf(70f, 80f, 90f)) selection.dragTo(2, ViewerTextPoint(x, 30f))
        selection.endDrag()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        for (x in listOf(40f, 30f)) selection.dragTo(2, ViewerTextPoint(x, 30f))
        selection.endDrag()

        repeat(3) { doc.openGate() }
        assertEquals(listOf("caret 2 70.0,30.0", "caret 2 90.0,30.0", "caret 2 30.0,30.0"), doc.caretCalls)
        assertEnds(90f, 30f)
        assertNull(selection.dragged)
    }

    @Test
    fun theSameHandleTakenAgainWhileItWaitsForItsPlaceGoesOnFromThere() {
        val doc = waitingDocument()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        selection.dragTo(2, ViewerTextPoint(90f, 30f))
        selection.endDrag()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        doc.openGate()
        assertEnds(10f, 70f)
        assertEquals(70f, checkNotNull(selection.heldText()).center.x, 0f)
        selection.dragTo(2, ViewerTextPoint(80f, 30f))
        doc.openGate()
        assertEnds(10f, 90f)
        doc.openGate()
        assertEnds(10f, 80f)
        assertEquals(0, doc.waiting)
    }

    @Test
    fun onlyTheNewestPlaceOfAnEndWaitsAlsoWhenItsHandleIsTakenAgain() {
        val doc = waitingDocument()
        drag(ViewerSelection.Handle.END, 2 to 70f, 2 to 90f)
        drag(ViewerSelection.Handle.END, 2 to 80f)
        repeat(2) { doc.openGate() }
        assertEquals(listOf("caret 2 70.0,30.0", "caret 2 80.0,30.0"), doc.caretCalls)
        assertEnds(10f, 80f)
        assertEquals(0, doc.waiting)
    }

    @Test
    fun overSeveralPagesTheUpperHandleIsTheStart() {
        waitingDocument().caretGated = false
        drag(ViewerSelection.Handle.START, 1 to 70f)
        assertEnds(50f, 70f)
        drag(ViewerSelection.Handle.START, 1 to 60f)
        assertEnds(50f, 60f)
        drag(ViewerSelection.Handle.END, 2 to 40f)
        assertEnds(60f, 40f)
    }

    @Test
    fun anEndPulledOverTheOtherOneIsKnownAgainByItsPlace() {
        val doc = waitingDocument()
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(5f, 30f))
        doc.openGate()
        assertEnds(10f, 5f)
        selection.dragTo(2, ViewerTextPoint(4f, 30f))
        selection.endDrag()

        assertTrue(selection.beginDrag(ViewerSelection.Handle.START))
        doc.openGate()
        assertEnds(10f, 4f)
        selection.dragTo(2, ViewerTextPoint(2f, 30f))
        doc.openGate()
        assertEnds(10f, 2f)
    }

    @Test
    fun aDragIsOverOnlyWhenItsFinalHighlightIsShown() {
        val doc = waitingDocument()
        doc.caretGated = false
        val shown = doc.holdHighlights()
        drag(ViewerSelection.Handle.END, 2 to 90f)
        assertEnds(10f, 90f)
        assertHandlesAt(10f, 50f)
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        shown.complete(Unit)
        assertHandlesAt(10f, 90f)
        assertNull(selection.dragged)

        val broken = doc.holdHighlights()
        drag(ViewerSelection.Handle.START, 2 to 30f)
        assertEquals(ViewerSelection.Handle.START, selection.dragged)
        broken.completeExceptionally(IllegalStateException("broken page"))
        assertNull(selection.startHandle())
        assertNull(selection.dragged)
    }

    @Test
    fun aDragThatEndsWhereItBeganIsOverWithItsLastPlace() {
        val doc = waitingDocument()
        drag(ViewerSelection.Handle.END, 2 to 50f)
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        doc.openGate()
        assertEnds(10f, 50f)
        assertNull(selection.dragged)
    }

    @Test
    fun aHighlightNobodyNeedsAnyMoreDoesNotKeepTheDragOpen() {
        val doc = waitingDocument()
        doc.caretGated = false
        doc.holdHighlights()
        drag(ViewerSelection.Handle.END, 2 to 90f)
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        selection.onVisible(5..6)
        assertNull(selection.dragged)
        assertTrue(selection.isActive)
    }

    @Test
    fun anOlderHighlightArrivingLateDoesNotEndTheDrag() {
        val doc = waitingDocument()
        doc.caretGated = false
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        val (older, newer) = listOf(70f, 90f).map { x -> doc.holdHighlights().also { selection.dragTo(2, ViewerTextPoint(x, 30f)) } }
        selection.endDrag()
        older.complete(Unit)
        assertHandlesAt(10f, 50f)
        assertEquals(ViewerSelection.Handle.END, selection.dragged)
        newer.complete(Unit)
        assertHandlesAt(10f, 90f)
        assertNull(selection.dragged)
    }

    @Test
    fun aReleasedEndStaysWhereItIsWhenTheOtherHandleIsTakenBeforeItsHighlightIsShown() {
        val doc = waitingDocument()
        doc.caretGated = false
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        assertHandlesAt(10f, 70f)
        val shown = doc.holdHighlights()
        selection.dragTo(2, ViewerTextPoint(90f, 30f))
        selection.endDrag()
        drag(ViewerSelection.Handle.START, 2 to 5f)
        assertEnds(90f, 5f)
        shown.complete(Unit)
        assertHandlesAt(5f, 90f)
        assertNull(selection.dragged)
    }

    @Test
    fun aHandleTakenAgainAtItsOldPlaceMovesItsOwnEndHoweverFarThatIsAlready() {
        val doc = waitingDocument()
        doc.holdHighlights()
        drag(ViewerSelection.Handle.END, 2 to 150f, 2 to 300f)
        doc.openGate()
        assertEnds(10f, 150f)
        assertHandlesAt(10f, 50f)
        drag(ViewerSelection.Handle.END, 2 to 60f)
        repeat(2) { doc.openGate() }
        assertEnds(10f, 60f)
    }

    @Test
    fun everyShownHandleKnowsItsEndThroughSeveralGrabsToo() {
        val doc = waitingDocument()
        doc.caretGated = false
        val shown = doc.holdHighlights()
        drag(ViewerSelection.Handle.END, 2 to 4f)
        drag(ViewerSelection.Handle.START, 2 to 30f)
        assertEnds(4f, 30f)
        assertHandlesAt(10f, 50f)
        drag(ViewerSelection.Handle.END, 2 to 70f)
        assertEnds(30f, 70f)
        shown.complete(Unit)
        assertHandlesAt(30f, 70f)
    }

    @Test
    fun anEndBackFromTheNextPageIsKnownWhileThePageStillShowsTheOldHighlight() {
        for ((handle, place) in listOf(ViewerSelection.Handle.START to 40f, ViewerSelection.Handle.END to 60f)) {
            val doc = waitingDocument()
            doc.caretGated = false
            drag(ViewerSelection.Handle.END, 3 to 70f)
            val shown = doc.holdHighlights()
            drag(ViewerSelection.Handle.END, 2 to 5f)
            assertEnds(10f, 5f)
            assertHandlesAt(10f, 100f)
            drag(handle, 2 to place)
            if (handle == ViewerSelection.Handle.START) assertEnds(5f, 40f) else assertEnds(10f, 60f)
            shown.complete(Unit)
            assertNull(selection.dragged)
        }
    }

    @Test
    fun anEndPulledOverTheEdgeOfAnotherPageIsHeldAtTheNearestSelectedLetter() {
        for (isBackwards in listOf(false, true)) {
            val lines = shownLines(isBackwards)
            drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 3)
            assertHandlesOn(2, 2)
            assertStands(lines.place(1, 5), isAhead = isBackwards, selection.startHandle())
            assertStands(lines.place(2, TextLines.LETTERS), isAhead = !isBackwards, selection.endHandle())
            assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
            assertEquals(2, checkNotNull(selection.heldText()).page)
            selection.dragTo(2, lines.place(2, 10))
            selection.endDrag()
            assertLetters(lines, 45, 90)

            drag(ViewerSelection.Handle.START, lines.place(2, TextLines.LETTERS), page = 1)
            assertHandlesOn(2, 2)
            assertStands(lines.place(0, 0), isAhead = isBackwards, selection.startHandle())
            assertStands(lines.place(2, 10), isAhead = !isBackwards, selection.endHandle())
            drag(ViewerSelection.Handle.START, lines.place(0, 10))
            assertLetters(lines, 10, 90)
        }
    }

    @Test
    fun aPageWithoutTextLeavesTheHandleAtTheLastLetterBeforeIt() {
        val lines = TextLines(isBackwards = false)
        wordOn(lines).blankPages = setOf(3)

        for ((page, letter) in listOf(3 to 20, 4 to 0)) {
            drag(ViewerSelection.Handle.END, lines.place(0, letter), page)
            assertHandlesOn(2, 2)
            assertStands(lines.place(2, TextLines.LETTERS), isAhead = true, selection.endHandle())
        }
        drag(ViewerSelection.Handle.END, lines.place(0, 7), page = 4)
        assertHandlesOn(2, 4)
        assertStands(lines.place(0, 7), isAhead = true, selection.endHandle())
    }

    @Test
    fun whereNothingIsSelectedOnAnyPageThereIsNoHandle() {
        val lines = shownLines(isBackwards = false)
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 3)
        drag(ViewerSelection.Handle.START, lines.place(2, TextLines.LETTERS))
        assertHandlesOn(null, null)
        assertTrue(selection.isActive)
    }

    @Test
    fun theHandleStaysWhenThePageItsEndStandsOnIsScrolledOut() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 3)
        doc.calls.clear()

        selection.onVisible(2..2)
        assertHandlesOn(2, 2)
        selection.onVisible(5..6)
        assertHandlesOn(null, null)
        selection.onVisible(1..2)
        assertHandlesOn(2, 2)
        assertTrue(doc.calls.none { it.startsWith("highlight 3") })

        drag(ViewerSelection.Handle.END, lines.place(2, 10))
        assertLetters(lines, 45, 90)
        selection.onVisible(3..3)
        assertHandlesOn(null, null)
    }

    @Test
    fun theHandleStaysWhenPagesWithoutTextAreScrolledOut() {
        val lines = TextLines(isBackwards = false)
        wordOn(lines).blankPages = setOf(3, 4)
        drag(ViewerSelection.Handle.END, lines.place(0, 5), page = 4)
        assertHandlesOn(2, 2)
        selection.onVisible(2..2)
        assertHandlesOn(2, 2)
    }

    @Test
    fun aPageWithoutTextThatIsLeftBeforeItsAnswerIsStillAskedFor() {
        val lines = TextLines(isBackwards = false)
        val doc = document()
        doc.lines = lines
        doc.blankPages = setOf(3, 4, 6, 7)
        for ((handle, far, place) in listOf(
            Triple(ViewerSelection.Handle.END, 8, lines.place(0, 0)),
            Triple(ViewerSelection.Handle.START, 2, lines.place(2, TextLines.LETTERS))
        )) {
            selection.onVisible(5..5)
            selection.selectWord(5, lines.place(1, 6), 3f)
            doc.calls.clear()
            val busy = doc.holdHighlights()
            assertTrue(selection.beginDrag(handle))
            selection.dragTo(far, place)
            selection.onVisible(far..far)
            selection.endDrag()
            busy.complete(Unit)
            assertHandlesOn(null, null)
            assertTrue(doc.calls.none { it.endsWith("null null") })

            selection.onVisible(5..5)
            assertHandlesOn(5, 5)
        }
    }

    @Test
    fun theOldAnswerOfAPageFullySelectedByNowIsNotBelieved() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 3)
        assertHandlesOn(2, 2)
        doc.caretGated = true
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 4)
        selection.onVisible(2..2)
        doc.pageGates = mapOf(3 to CompletableDeferred())
        doc.openGate()
        assertHandlesOn(2, null)
        doc.pageGates.getValue(3).complete(Unit)
        assertHandlesOn(2, null)
        selection.onVisible(2..3)
        assertHandlesOn(2, 3)
    }

    @Test
    fun outOfSightOnlyThePagesUpToTheHandleAreAskedFor() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        doc.calls.clear()
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 8)
        assertEquals(listOf("highlight 7 null null"), doc.calls.filter { it.endsWith("null null") && it.split(" ")[1].toInt() > 4 })
        selection.onVisible(7..8)
        assertHandlesOn(null, 7)
        assertEquals(1, doc.calls.count { it.startsWith("highlight 7") })
    }

    @Test
    fun theBoxesOfAPageInBetweenAreDroppedWhenItIsScrolledOut() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        drag(ViewerSelection.Handle.END, lines.place(0, 5), page = 4)
        for ((visible, calls) in listOf(2..2 to emptyList(), 2..4 to listOf("highlight 3 null null"))) {
            doc.calls.clear()
            selection.onVisible(visible)
            assertEquals(calls, doc.calls)
        }
    }

    @Test
    fun aPageFullySelectedByNowIsNotTakenForAnEmptyOne() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 3)
        doc.caretGated = true
        drag(ViewerSelection.Handle.END, lines.place(0, 0), page = 4)
        selection.onVisible(2..2)
        doc.openGate()
        assertHandlesOn(2, null)
        selection.onVisible(2..3)
        assertHandlesOn(2, 3)
    }

    @Test
    fun theHandleWaitsUntilItIsKnownWhetherAnythingIsSelectedOnItsPage() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        for ((letter, pages) in listOf(0 to (null to 2), 10 to (2 to null))) {
            selection.onVisible(0..3)
            val shown = doc.holdHighlights()
            drag(ViewerSelection.Handle.END, lines.place(0, letter), page = 3)
            selection.onVisible(2..2)
            assertHandlesOn(2, pages.first)
            shown.complete(Unit)
            assertHandlesOn(2, pages.second)
            assertNull(selection.dragged)
        }
    }

    @Test
    fun theOtherEndLeavesNothingSelectedOnItsPageOutOfSight() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        drag(ViewerSelection.Handle.END, lines.place(2, TextLines.LETTERS))
        doc.caretGated = true
        drag(ViewerSelection.Handle.START, lines.place(0, 10), page = 3)
        selection.onVisible(3..3)
        doc.openGate()
        assertHandlesOn(3, 3)
        assertStands(lines.place(0, 0), isAhead = false, selection.startHandle())
        assertStands(lines.place(0, 10), isAhead = true, selection.endHandle())
    }

    @Test
    fun aPageLeftBeforeItsFingerPointFindsAPlaceIsStillAskedOnce() {
        val lines = TextLines(isBackwards = false)
        val doc = wordOn(lines)
        for ((letter, page) in listOf(0 to 2, 10 to null)) {
            selection.onVisible(0..3)
            doc.caretGated = true
            drag(ViewerSelection.Handle.END, lines.place(0, letter), page = 3)
            selection.onVisible(2..2)
            doc.calls.clear()
            doc.openGate()
            assertHandlesOn(2, page)
            selection.onVisible(1..2)
            selection.onVisible(2..2)
            assertHandlesOn(2, page)
            assertEquals(1, doc.calls.count { it.startsWith("highlight 3") })
            assertNull(selection.rectanglesOf(3))
        }
    }

    @Test
    fun aNewSelectionDropsAFingerPointStillWaitingForItsPosition() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.caretGated = true
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))

        selection.dragTo(2, ViewerTextPoint(70f, 30f))
        selection.selectAll(3)
        doc.openGate()

        assertTrue(selection.isWholePage(3))
        assertEquals(ViewerSelection.Anchor(3, null), selection.last)
        assertNull(selection.dragged)
    }

    @Test
    fun aHandleOnAnInvisiblePageCannotBeDragged() {
        document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.onVisible(5..6)

        assertFalse(selection.beginDrag(ViewerSelection.Handle.END))
        assertNull(selection.rectanglesOf(2))
    }

    @Test
    fun whatIsDrawnFollowsTheVisiblePagesToo() {
        shownLines(isBackwards = false)
        for (read in listOf({ selection.endHandle() }, { selection.highlightOf(2) })) {
            selection.onVisible(2..2)
            val reads = HashSet<Any>()
            assertNotNull(Snapshot.observe(readObserver = { reads += it }) { read() })
            Snapshot.sendApplyNotifications()
            var redrawn = false
            val observer = Snapshot.registerApplyObserver { changed, _ -> if (changed.any { it in reads }) redrawn = true }
            selection.onVisible(5..6)
            Snapshot.sendApplyNotifications()
            observer.dispose()
            assertTrue(redrawn)
            assertNull(read())
        }
    }

    @Test
    fun copyJoinsThePagesWithLineBreaks() = runBlocking {
        val doc = document()
        selection.onVisible(2..4)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.beginDrag(ViewerSelection.Handle.END)
        selection.dragTo(4, ViewerTextPoint(70f, 40f))
        doc.calls.clear()

        val text = selection.copyText()

        assertEquals("p2\np3\np4", text)
        assertEquals(listOf("copy 2 10.0,25.0 null", "copy 3 null null", "copy 4 null 70.0,40.0"), doc.calls)
    }

    @Test
    fun copyRefusesTooManyPagesWithoutReadingThem() = runBlocking {
        val doc = document(pageCount = 2_000, wordPage = 0)
        selection.onVisible(0..0)
        selection.selectWord(0, ViewerTextPoint(20f, 25f), 3f)
        selection.beginDrag(ViewerSelection.Handle.END)
        selection.dragTo(ViewerSelection.MAX_COPY_PAGES, ViewerTextPoint(1f, 1f))
        doc.calls.clear()

        assertNull(selection.copyText())
        assertTrue(doc.calls.isEmpty())

        selection.dragTo(ViewerSelection.MAX_COPY_PAGES - 1, ViewerTextPoint(1f, 1f))
        assertNotNull(selection.copyText())
    }

    @Test
    fun copyRefusesTooMuchText() = runBlocking {
        val doc = document()
        doc.pageTexts = { "x".repeat(ViewerSelection.MAX_COPY_CHARS / 2) }
        selection.onVisible(2..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.beginDrag(ViewerSelection.Handle.END)
        selection.dragTo(3, ViewerTextPoint(70f, 40f))

        assertNull(selection.copyText())

        doc.pageTexts = { "x".repeat(ViewerSelection.MAX_COPY_CHARS / 2 - 1) }
        assertEquals(ViewerSelection.MAX_COPY_CHARS - 1, selection.copyText()?.length)
    }

    @Test
    fun aSelectionClearedWhileItIsCopiedIsStillCopiedWhole() = runBlocking {
        val doc = document()
        selection.onVisible(2..4)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.beginDrag(ViewerSelection.Handle.END)
        selection.dragTo(4, ViewerTextPoint(70f, 40f))
        doc.pageTexts = { page ->
            if (page == 3) selection.clear()
            "p$page"
        }

        assertEquals("p2\np3\np4", selection.copyText())
    }

    @Test
    fun selectAllCoversTheWholePageAndIsRecognised() = runBlocking {
        val doc = document()
        selection.onVisible(2..4)

        selection.selectAll(3)

        assertTrue(selection.isWholePage(3))
        assertFalse(selection.isWholePage(2))
        assertEquals(listOf("highlight 3 null null"), doc.calls)
        assertEquals("p3", selection.copyText())
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(3, ViewerTextPoint(60f, 15f))
        assertFalse(selection.isWholePage(3))
        assertEquals("highlight 3 0.0,15.0 60.0,15.0", doc.calls.last())
    }

    @Test
    fun theWholePageTakesThePlaceOfTheSelectionInOneStepWithItsHighlight() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val before = selection.range
        val shown = doc.holdHighlights()

        selection.selectAll(2)

        assertArrayEquals(word.highlight.rectangles, selection.rectanglesOf(2), 0f)
        assertHandlesAt(10f, 50f)
        assertEquals(before, selection.range)
        assertFalse(selection.isWholePage(2))
        assertFalse(selection.showsMenu)
        assertEquals(1, selection.madeCount)

        shown.complete(Unit)

        assertArrayEquals(floatArrayOf(0f, 10f, 100f, 20f), selection.rectanglesOf(2), 0f)
        assertHandlesAt(0f, 100f)
        assertTrue(selection.isWholePage(2))
        assertTrue(selection.showsMenu)
        assertEquals(2, selection.madeCount)
        assertEquals(1, doc.calls.count { it.startsWith("highlight") })
    }

    @Test
    fun everyPageOfTheSelectionStaysOnTheScreenUntilTheWholePageIsHighlighted() {
        for (page in 2..4) {
            val doc = document()
            doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
            selection.onVisible(0..5)
            selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
            drag(ViewerSelection.Handle.END, 4 to 70f)
            val before = (2..4).map { checkNotNull(selection.rectanglesOf(it)) }
            val shown = doc.holdHighlights()

            selection.selectAll(page)
            selection.onVisible(1..5)

            assertHandlesOn(2, 4)
            assertEquals(before, (2..4).map(selection::rectanglesOf))

            shown.complete(Unit)

            assertTrue(selection.isWholePage(page))
            assertHandlesOn(page, page)
            assertEquals(listOf(page), (0..5).filter { selection.rectanglesOf(it) != null })
        }
    }

    @Test
    fun aWholePageStillAwaitedGivesWayToWhatComesAfterIt() {
        val later = listOf(
            null to { selection.clear() },
            null to { selection.attach(null) },
            2 to { selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f) },
            2 to { drag(ViewerSelection.Handle.END, 2 to 70f) },
            3 to { selection.selectAll(3) }
        )
        for ((page, step) in later) {
            val doc = document()
            selection.onVisible(0..3)
            selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
            val awaited = doc.holdHighlights()
            selection.selectAll(2)
            doc.highlightGate = null

            step()
            awaited.complete(Unit)

            assertEquals(listOfNotNull(page), (0..3).filter { selection.rectanglesOf(it) != null })
            assertEquals(page == 3, selection.isWholePage(3))
            assertFalse(selection.isWholePage(2))
            assertHandlesOn(page, page)
            assertEquals(page != null, selection.showsMenu)
        }
    }

    @Test
    fun aWordStillAwaitedGivesWayToAHandleTakenAfterIt() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val awaited = CompletableDeferred<Unit>().also { doc.wordGate = it }
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        assertTrue(selection.isChanging)

        drag(ViewerSelection.Handle.END, 2 to 70f)
        awaited.complete(Unit)

        assertFalse(selection.isChanging)
        assertEnds(10f, 70f)
        assertEquals(1, selection.madeCount)
        assertTrue(selection.showsMenu)
    }

    @Test
    fun aSelectionCountsAsAskedForWhenTheFingerActsNotWhenItsAnswerComes() {
        fun counts() = selection.askedCount to selection.madeCount
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.selectAll(2)
        assertEquals(0 to 0, counts())
        val doc = document()
        selection.onVisible(0..3)
        val found = CompletableDeferred<Unit>().also { doc.wordGate = it }
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        assertEquals(1 to 0, counts())
        found.complete(Unit)
        assertEquals(1 to 1, counts())
        val shown = doc.holdHighlights()
        selection.selectAll(2)
        assertEquals(2 to 1, counts())
        shown.complete(Unit)
        assertEquals(2 to 2, counts())
    }

    @Test
    fun aPressBesideTheTextDoesNotStopTheWholePageStillAwaited() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val awaited = doc.holdHighlights()
        selection.selectAll(2)

        selection.selectWord(1, ViewerTextPoint(20f, 25f), 3f)
        awaited.complete(Unit)

        assertTrue(selection.isWholePage(2))
    }

    @Test
    fun onlyTheLastAnswerAskedForChangesTheSelection() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val wordGate = CompletableDeferred<Unit>().also { doc.wordGate = it }
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val (older, newer) = List(2) { doc.holdHighlights().also { selection.selectAll(2) } }

        wordGate.complete(Unit)
        older.complete(Unit)

        assertArrayEquals(word.highlight.rectangles, selection.rectanglesOf(2), 0f)
        assertFalse(selection.isWholePage(2))
        assertEquals(1, selection.madeCount)

        newer.complete(Unit)

        assertTrue(selection.isWholePage(2))
        assertArrayEquals(floatArrayOf(0f, 10f, 100f, 20f), selection.rectanglesOf(2), 0f)
        assertEquals(2, selection.madeCount)
    }

    @Test
    fun whatTakesThePlaceOfASelectionLetsGoOfItsHeldHandle() {
        val steps = listOf({ selection.clear() }, { selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f) }, { selection.selectAll(2) })
        for (step in steps) {
            val doc = document()
            doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
            selection.onVisible(0..3)
            selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
            assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
            selection.dragTo(2, ViewerTextPoint(70f, 25f))
            assertNotNull(selection.heldText())

            step()

            assertNull(selection.dragged)
            assertNull(selection.heldText())
            val range = selection.range
            selection.dragTo(2, ViewerTextPoint(90f, 25f))
            assertEquals(range, selection.range)
            if (selection.beginDrag(ViewerSelection.Handle.START)) assertEquals(0f, checkNotNull(selection.heldText()).away, 0f)
        }
    }

    @Test
    fun aWholePageAwaitedOutOfSightIsThereOnTheWayBack() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        val shown = doc.holdHighlights()
        selection.selectAll(2)

        selection.onVisible(5..6)
        shown.complete(Unit)
        assertNull(selection.rectanglesOf(2))
        selection.onVisible(1..2)

        assertTrue(selection.isWholePage(2))
        assertHandlesAt(0f, 100f)
        assertEquals(1, doc.calls.count { it == "highlight 2 null null" })
    }

    @Test
    fun aPageThatCannotBeReadEndsTheWaitWithNothingToShow() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        doc.failingPages = setOf(2)

        selection.selectAll(2)

        assertTrue(selection.isWholePage(2))
        assertTrue(selection.showsMenu)
        assertEquals(0, checkNotNull(selection.rectanglesOf(2)).size)
        assertHandlesOn(null, null)
    }

    @Test
    fun theMenuOfAPressedWordComesWhenTheFingerIsLifted() {
        val doc = document()
        selection.onVisible(0..3)
        for (made in 1..2) {
            selection.pressed()
            val gate = CompletableDeferred<Unit>().also { doc.wordGate = it }
            selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
            assertEquals(made > 1, selection.showsMenu)
            gate.complete(Unit)
            assertEquals(made, selection.madeCount)
            assertFalse(selection.showsMenu)
            selection.released()
            assertTrue(selection.showsMenu)
        }
    }

    @Test
    fun aPressBesideTheTextLeavesTheMenuAndAWordFoundAfterTheLiftShowsItsOwn() {
        val doc = document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)

        selection.pressed()
        selection.selectWord(1, ViewerTextPoint(20f, 25f), 3f)
        assertTrue(selection.showsMenu)
        val gate = CompletableDeferred<Unit>().also { doc.wordGate = it }
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.released()
        gate.complete(Unit)

        assertEquals(2, selection.madeCount)
        assertTrue(selection.showsMenu)
    }

    @Test
    fun aHeldHandleHidesTheMenuUntilItsFinalHighlightIsShown() {
        val doc = document()
        doc.carets = { _, point -> ViewerTextPoint(point.x, 25f) }
        selection.onVisible(0..3)
        assertFalse(selection.showsMenu)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        assertFalse(selection.showsMenu)
        assertTrue(selection.isChanging)
        val shown = doc.holdHighlights()
        selection.dragTo(2, ViewerTextPoint(70f, 25f))
        selection.endDrag()
        assertFalse(selection.showsMenu)
        assertTrue(selection.isChanging)

        shown.complete(Unit)

        assertTrue(selection.showsMenu)
        assertFalse(selection.isChanging)
    }

    @Test
    fun aHandleDragKeepsTheOtherEndOnTheTextLineEvenWhenItsBoxIsMoved() {
        val doc = document()
        doc.boxShift = 5f
        selection.onVisible(2..4)
        selection.selectAll(3)

        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(3, ViewerTextPoint(60f, 15f))

        assertArrayEquals(floatArrayOf(0f, 15f, 60f, 25f), selection.rectanglesOf(3), 0f)
        assertEquals("highlight 3 0.0,15.0 60.0,15.0", doc.calls.last())
    }

    @Test
    fun clearForgetsTheSelection() {
        document()
        selection.onVisible(0..3)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)

        selection.clear()

        assertFalse(selection.isActive)
        assertNull(selection.rectanglesOf(2))
        assertNull(selection.startHandle())
        assertTrue(selection.pages.isEmpty())
    }

    @Test
    fun everyNewSelectionCountsTheSameWordAgainToo() {
        document()
        selection.onVisible(0..3)

        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)
        selection.selectWord(2, ViewerTextPoint(20f, 25f), 3f)

        assertEquals(ViewerSelection.Anchor(2, word.from), selection.first)
        assertEquals(2, selection.madeCount)

        selection.selectWord(1, ViewerTextPoint(20f, 25f), 3f)
        assertTrue(selection.beginDrag(ViewerSelection.Handle.END))
        selection.dragTo(2, ViewerTextPoint(70f, 25f))
        selection.endDrag()
        assertEquals(2, selection.madeCount)

        selection.selectAll(2)
        selection.clear()
        assertEquals(3, selection.madeCount)
    }

    private companion object {
        const val LINE_HEIGHT = 10f
    }
}
