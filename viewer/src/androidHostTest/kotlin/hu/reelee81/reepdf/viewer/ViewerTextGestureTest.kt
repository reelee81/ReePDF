package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntSize
import java.io.File
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ViewerTextGestureTest {
    private val frames = BroadcastFrameClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + frames)
    private val state = ViewerState("test.pdf", true, scope)
    private val editor = state.editor
    private val fonts = ViewerTextFonts { File("../app/src/main/res/font/roboto_regular.ttf").readBytes() }
    private val reach = ViewerTouch(
        handleRadius = 24f,
        handleSlop = 24f,
        wordTolerance = 16f,
        edge = 80f,
        edgeStep = 20f,
        strokeStep = 2f,
        eraserTolerance = 20f,
        signatureSlop = 16f,
        signatureReach = 48f,
        signatureMargin = 8f,
        readableText = 32f
    )
    private var focusAsked = 0
    private val opened = ArrayList<Offset>()
    private val hooks = EditHooks(askFocus = { focusAsked++ }, opened = { opened += it }, placed = { })

    @Before
    fun setUp() {
        state.open(ViewerWait.Reason.OPENING, 0) { EditableDocument(FakeTextDocument(3)) }
        state.onSize(VIEW_WIDTH, VIEW_HEIGHT, SPACING)
        editor.textFonts = fonts
        state.startEditing()
        editor.selectTool(ViewerEditTool.TEXT)
    }

    @After
    fun tearDown() {
        state.close()
        scope.cancel()
    }

    @Test
    fun aTapPutsTheCaretAndADragBeforeTheLongPressMovesTheBox() {
        box(WORDS)
        assertEquals(ViewerDragEnd.DONE, touch(letter(9), lift(100)))
        assertTrue(open().cursor in 9..10)
        assertFalse(open().hasSelection)
        assertEquals(1, focusAsked)

        val before = checkNotNull(state.typedBox())
        val start = letter(9)
        assertEquals(ViewerDragEnd.DONE, touch(start, move(50, start + Offset(60f, 40f)), move(80, start + Offset(90f, 60f)), lift(100)))
        val slop = Offset(60f, 40f) * (SLOP / Offset(60f, 40f).getDistance())
        assertEquals(before.left + 90f - slop.x, checkNotNull(state.typedBox()).left, 0.1f)
        assertEquals(before.top + 60f - slop.y, checkNotNull(state.typedBox()).top, 0.1f)
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun aSlowDragStartsTheBoxWithoutAJump() {
        box(WORDS)
        val before = boxOnScreen().left
        val start = letter(9)
        val lefts = arrayListOf(before)
        val steps = (1..12).flatMap { step ->
            listOf(move(step * 15L, start + Offset(step * 4f, 0f)), check { lefts += boxOnScreen().left })
        }
        touch(start, *steps.toTypedArray(), lift(200))

        assertEquals(before, lefts[4], 0.01f)
        for ((from, to) in lefts.drop(4).zipWithNext()) assertEquals(4f, to - from, 0.1f)
        assertEquals(before + 48f - SLOP, boxOnScreen().left, 0.1f)
    }

    @Test
    fun aHeldFingerSelectsTheWordAndDraggingOnExtendsIt() {
        box(WORDS)
        val end = touch(
            letter(5),
            held(),
            check {
                assertTrue(editor.holdsSelection)
                assertEquals(TextRange(4, 7), shown())
            },
            move(500, letter(5) + Offset(1f, 0f)),
            check { assertEquals(TextRange(4, 7), shown()) },
            move(600, letter(10)),
            check { assertTrue(open().anchor == 4 && open().cursor > 7) },
            move(700, edge(0)),
            lift(800)
        )

        assertEquals(ViewerDragEnd.DONE, end)
        assertEquals(TextRange(7, 0), shown())
        assertTrue(open().touch)
        assertFalse(editor.holdsSelection)
        assertEquals(1, editor.undoSteps)
    }

    @Test
    fun aFingerLiftedJustAsTheLongPressIsDueSelectsTheWordAndHoldsNothing() {
        box(WORDS)
        assertEquals(ViewerDragEnd.DONE, touch(letter(5), lift(LONG_PRESS)))
        assertEquals(TextRange(4, 7), shown())
        assertTrue(open().touch)
        assertFalse(editor.holdsSelection)

        editor.commitTyping()
        assertEquals(ViewerDragEnd.DONE, touch(letter(10), lift(LONG_PRESS + 5)))
        assertEquals(TextRange(8, 13), shown())
        assertFalse(editor.holdsSelection)
    }

    @Test
    fun typingWhileTheFingerHoldsTheSelectionEndsTheHoldAndTheFingerDoesNothingMore() {
        box(WORDS)
        touch(
            letter(10),
            held(),
            move(500, letter(5)),
            check {
                assertEquals(13, open().anchor)
                editor.typeText("one", 3)
                assertFalse(editor.holdsSelection)
            },
            move(600, edge(1)),
            move(700, Offset(letter(1).x, VIEW_HEIGHT - 1f)),
            check {
                val top = checkNotNull(state.viewport).scrollY
                frames(2)
                assertEquals(top, checkNotNull(state.viewport).scrollY, 0.0)
            },
            lift(800)
        )

        assertEquals("one", open().mark.text?.text)
        assertEquals(TextRange(3), shown())
        assertFalse(open().touch)
    }

    @Test
    fun aHoldAtTheEdgeScrollsOnlyAfterTheFingerMovedAndOnlyToTheEndOfTheBox() {
        box(LINES)
        val line = LINES.indexOf("line 30")
        state.scrollBy(0.0, at(line).y - 40.0)
        val start = at(line)
        val top = scrolled()
        touch(
            start,
            held(),
            check {
                frames(2)
                assertEquals(top, scrolled(), 0.0)
            },
            move(500, start + Offset(0f, -30f)),
            check {
                frames(3)
                assertTrue(scrolled() < top)
                frames(2_000)
                assertEquals(reach.signatureMargin, boxOnScreen().top, 1f)
                assertTrue(open().cursor in 0..1)
            },
            lift(600)
        )
    }

    @Test
    fun aBoxThatIsWhollyShownNeverMovesWhileItsSelectionGrows() {
        box(WORDS, 500f)
        state.setUncoveredHeight(KEYBOARD_TOP)
        state.scrollBy(0.0, boxOnScreen().bottom - (KEYBOARD_TOP - 60.0))
        val start = letter(5)
        assertTrue(start.y > KEYBOARD_TOP - reach.edge)
        val top = scrolled()
        touch(
            start,
            held(),
            move(500, letter(9)),
            check {
                frames(120)
                assertEquals(top, scrolled(), 0.0)
                assertEquals(4, open().anchor)
                assertTrue(open().cursor in 9..10)
            },
            lift(600)
        )
        assertEquals(top, scrolled(), 0.0)
    }

    @Test
    fun aHandleHeldStillAtTheEdgeNeitherScrollsNorSelectsMoreUntilItMoves() {
        box(LINES)
        state.setUncoveredHeight(KEYBOARD_TOP)
        val line = LINES.indexOf("line 40")
        editor.selectText(0, pagePoint(line + 1))
        editor.endSelecting()
        assertEquals(TextRange(line, line + 4), shown())
        state.scrollBy(0.0, checkNotNull(state.typedCaretLine(line + 4)).second.y - (KEYBOARD_TOP - 90.0))
        val start = checkNotNull(state.typedCaretLine(line + 4)).second + Offset(24f, 24f)
        assertTrue(start.y > KEYBOARD_TOP - reach.edge)
        val top = scrolled()
        touch(
            start,
            check {
                frames(60)
                assertEquals(top, scrolled(), 0.0)
            },
            move(30, start + Offset(1f, 2f)),
            check {
                frames(60)
                assertEquals(top, scrolled(), 0.0)
                assertEquals(TextRange(line, line + 4), shown())
            },
            move(60, start + Offset(0f, 30f)),
            check {
                frames(3)
                assertTrue(scrolled() > top)
                frames(2_000)
                assertEquals(KEYBOARD_TOP - reach.handleRadius * 2, boxOnScreen().bottom, 1f)
                assertEquals(line, open().anchor)
                assertEquals(LINES.indexOf("line 49") + 4, open().cursor)
            },
            lift(90)
        )
    }

    @Test
    fun aHandleOfThePageScrollsAtTheEdgeOnlyAfterTheFingerMoved() {
        val anchor = Offset(400f, VIEW_HEIGHT - 60f)
        val grab = ViewerHandleGrab(ViewerSelection.Handle.END, anchor, 30f)
        val start = anchor + Offset(24f, 24f)
        val top = scrolled()
        run(
            start,
            { down ->
                dragHandle(state, down, grab, reach, scope)
                ViewerDragEnd.DONE
            },
            check {
                frames(60)
                assertEquals(top, scrolled(), 0.0)
            },
            move(30, start + Offset(4f, 0f)),
            check {
                frames(60)
                assertEquals(top, scrolled(), 0.0)
            },
            move(60, start + Offset(40f, 0f)),
            check {
                frames(3)
                assertTrue(scrolled() > top)
            },
            lift(90)
        )
    }

    @Test
    fun theCropperAndThePlacerKeepScrollingUnderAStillFingerAtTheEdge() {
        val start = Offset(400f, VIEW_HEIGHT - 20f)
        val top = scrolled()
        var ended = 0
        run(
            start,
            autoScrollDrag(state.surface, scope, reach.edge, reach.edgeStep, { _, _ -> }, { ended++ }),
            check {
                frames(3)
                assertTrue(scrolled() > top)
            },
            lift(60)
        )
        assertEquals(1, ended)
    }

    @Test
    fun aDragTheSystemTakesAwayLeavesTheBoxWhereItWas() {
        box(WORDS)
        val box = boxOnScreen()
        val start = letter(9)
        assertEquals(ViewerDragEnd.DONE, touch(start, move(50, start + Offset(60f, 40f)), check { assertTrue(boxOnScreen() != box) }, taken(80)))
        assertEquals(box, boxOnScreen())
        assertEquals(1, editor.undoSteps)

        assertEquals(ViewerDragEnd.DONE, touch(box.bottomRight, move(50, box.bottomRight + Offset(80f, 80f)), check { assertTrue(boxOnScreen() != box) }, taken(80)))
        assertEquals(box, boxOnScreen())
        assertEquals(1, editor.undoSteps)

        assertEquals(ViewerDragEnd.DONE, touch(box.bottomRight, move(50, box.bottomRight + Offset(80f, 80f)), lift(80)))
        assertTrue(boxOnScreen().width > box.width)
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun aPressTheSystemTakesAwayIsNoTap() {
        val empty = screen(200f, 500f)
        assertEquals(ViewerDragEnd.DONE, touch(empty, taken(60)))
        assertNull(editor.typing)
        assertEquals(0, focusAsked)

        box(WORDS)
        val before = open()
        touch(letter(5), taken(60))
        assertSame(before, editor.typing)
        assertNull(editor.draggedText)
        touch(boxOnScreen().bottomRight, taken(60))
        assertSame(before, editor.typing)
        assertNull(editor.draggedText)
        touch(empty, taken(60))
        assertSame(before, editor.typing)
        assertEquals(0, focusAsked)
        touch(empty, lift(60))
        assertNull(editor.typing)
    }

    @Test
    fun aFramedMarkStaysWhereItWasWhenTheSystemTakesTheFingerAway() {
        editor.selectTool(ViewerEditTool.FORM_MARK)
        val place = screen(200f, 500f)
        touchFrame(place, taken(60))
        assertNull(editor.framed)
        assertEquals(0, editor.undoSteps)
        touchFrame(place, lift(60))
        val placed = checkNotNull(editor.framed).mark
        assertEquals(1, editor.undoSteps)

        touchFrame(place, move(50, place + Offset(90f, 60f)), check { assertTrue(editor.movedFramed !== placed) }, taken(80))
        assertSame(placed, checkNotNull(editor.framed).mark)
        assertNull(editor.movedFramed)
        assertEquals(listOf(placed), editor.addedMarks(0))
        assertEquals(1, editor.undoSteps)

        touchFrame(place, move(50, place + Offset(90f, 60f)), lift(80))
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun aLongPressWithoutABoxOpensTheTextAndSelectsTheWord() {
        box(WORDS)
        editor.commitTyping()
        focusAsked = 0
        touch(letter(5), held(), check { assertEquals(TextRange(4, 7), shown()) }, lift(600))

        assertFalse(open().isNew)
        assertTrue(open().touch)
        assertEquals(1, focusAsked)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun aNewBoxIsZoomedToOnlyAfterTheReleaseAndNotWhenTwoFingersGoOn() {
        val empty = screen(200f, 500f)
        assertEquals(ViewerDragEnd.DONE, touch(empty, lift(100)))
        assertEquals(listOf(empty), opened)
        assertTrue(open().isNew)
        assertFalse(open().touch)
        editor.commitTyping()

        opened.clear()
        val end = touch(
            empty,
            held(),
            check {
                assertTrue(open().isNew && open().touch)
                assertTrue(opened.isEmpty())
            },
            lift(600)
        )
        assertEquals(ViewerDragEnd.DONE, end)
        assertEquals(listOf(empty), opened)
        editor.commitTyping()

        opened.clear()
        assertEquals(ViewerDragEnd.GESTURE, touch(empty, held(), Step.Fingers(500, listOf(empty, empty + Offset(200f, 0f)), pressed = true)))
        assertTrue(opened.isEmpty())
        assertFalse(editor.holdsSelection)
    }

    @Test
    fun aPressOutsideTheOpenBoxClosesItAtTheReleaseHoweverLongAndADragScrollsInstead() {
        box(WORDS)
        val outside = screen(200f, 500f)
        val closing = open()
        touch(outside, move(LONG_PRESS + 300, outside + Offset(2f, 2f)), check { assertSame(closing, editor.typing) }, lift(LONG_PRESS + 400))
        assertNull(editor.typing)

        box("second", 600f)
        val top = checkNotNull(state.viewport).scrollY
        assertEquals(ViewerDragEnd.PAN, touch(outside, move(LONG_PRESS + 300, outside), move(LONG_PRESS + 350, outside - Offset(0f, 60f))))
        assertNotNull(editor.typing)
        assertTrue(checkNotNull(state.viewport).scrollY > top)
    }

    @Test
    fun aHandleFollowsTheFingerAndTheBoxStays() {
        box(WORDS)
        editor.selectAllTyped()
        val box = checkNotNull(state.typedBox())
        val (_, anchor) = checkNotNull(state.typedCaretLine(WORDS.length))
        val start = anchor + Offset(24f, 24f)
        val shift = letter(5).x - anchor.x
        touch(
            start,
            move(30, start + Offset(shift, 0f)),
            check {
                assertTrue(editor.holdsSelection)
                assertEquals(0, open().anchor)
                assertTrue(open().cursor in 5..6)
            },
            lift(60)
        )

        assertFalse(editor.holdsSelection)
        assertTrue(editor.showsTypedHandles)
        assertEquals(box, state.typedBox())
        assertEquals(1, editor.undoSteps)
    }

    private fun box(text: String, y: Float = 100f) {
        editor.tapText(0, ViewerTextPoint(50f, y), PAGE_WIDTH, PAGE_HEIGHT, 2f)
        editor.typeText(text, text.length)
        line = text
        lineY = y
    }

    private var line = ""
    private var lineY = 0f

    private fun open(): ViewerTypingDraft = checkNotNull(editor.typing)

    private fun shown(): TextRange = TextRange(open().anchor, open().cursor)

    private fun screen(x: Float, y: Float): Offset = checkNotNull(state.screenRect(0, Rect(x, y, x, y))).topLeft

    private fun edge(index: Int): Offset {
        val offsets = ViewerTypedLayout.lines(fonts.font(400), line)[0].offsets
        return screen(50f + offsets[index] * ViewerMarkText.DEFAULT_SIZE, lineY)
    }

    private fun letter(index: Int): Offset = (edge(index) + edge(index + 1)) / 2f

    private fun at(index: Int): Offset {
        val (top, bottom) = checkNotNull(state.typedCaretLine(index))
        val (next, _) = checkNotNull(state.typedCaretLine(index + 1))
        return Offset((top.x + next.x) / 2, (top.y + bottom.y) / 2)
    }

    private fun pagePoint(index: Int): ViewerTextPoint = at(index).let { checkNotNull(state.pointOn(0, it.x, it.y)) }

    private fun boxOnScreen(): Rect = checkNotNull(state.typedBox())

    private fun scrolled(): Double = checkNotNull(state.viewport).scrollY

    private var time = 0L

    private fun frames(count: Int) = repeat(count) {
        time += 16_000_000L
        frames.sendFrame(time)
    }

    private fun touch(start: Offset, vararg steps: Step): ViewerDragEnd =
        run(start, checkNotNull(textGrab(state, start, reach, hooks, scope)), *steps)

    private fun touchFrame(start: Offset, vararg steps: Step): ViewerDragEnd =
        run(start, checkNotNull(frameGrab(state, start, reach, hooks, scope)), *steps)

    private fun run(start: Offset, drag: ViewerDrag, vararg steps: Step): ViewerDragEnd {
        val fingers = ScriptedFingers(start, ArrayDeque(steps.toList()))
        var end: Result<ViewerDragEnd>? = null
        suspend { drag(fingers, fingers.down) }.startCoroutine(Continuation(EmptyCoroutineContext) { end = it })
        return checkNotNull(end) { "The gesture never ended" }.getOrThrow().also { assertTrue("Some steps never ran", fingers.isDone) }
    }

    private fun move(at: Long, to: Offset) = Step.Fingers(at, listOf(to), pressed = true)

    private fun lift(at: Long) = Step.Fingers(at, emptyList(), pressed = false)

    private fun taken(at: Long) = Step.Fingers(at, emptyList(), pressed = false, consumed = true)

    private fun held(): Step = Step.Held

    private fun check(block: () -> Unit) = Step.Check(block)

    private sealed interface Step {
        class Fingers(val at: Long, val places: List<Offset>, val pressed: Boolean, val consumed: Boolean = false) : Step

        class Check(val block: () -> Unit) : Step

        data object Held : Step
    }

    private class LongPressIsDue : RuntimeException()

    private class ScriptedFingers(start: Offset, private val steps: ArrayDeque<Step>) : AwaitPointerEventScope {
        val down = PointerInputChange(
            id = PointerId(1),
            uptimeMillis = 0,
            position = start,
            pressed = true,
            previousUptimeMillis = 0,
            previousPosition = start,
            previousPressed = false,
            isInitiallyConsumed = false
        )
        val isDone: Boolean
            get() = steps.isEmpty()

        override val density = 2f
        override val fontScale = 1f
        override val size = IntSize(VIEW_WIDTH, VIEW_HEIGHT)
        override var currentEvent = PointerEvent(listOf(down))
        override val viewConfiguration = object : ViewConfiguration {
            override val longPressTimeoutMillis = LONG_PRESS
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = SLOP
        }

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
            while (true) {
                when (val step = steps.removeFirstOrNull() ?: throw AssertionError("The gesture waits for a finger that is already up")) {
                    is Step.Check -> step.block()
                    Step.Held -> throw LongPressIsDue()
                    is Step.Fingers -> {
                        currentEvent = event(step)
                        return currentEvent
                    }
                }
            }
        }

        override suspend fun <T> withTimeoutOrNull(timeMillis: Long, block: suspend AwaitPointerEventScope.() -> T): T? = try {
            block()
        } catch (_: LongPressIsDue) {
            null
        }

        private fun event(step: Step.Fingers): PointerEvent {
            val last = currentEvent.changes
            val places = step.places.ifEmpty { listOf(last.first().position) }
            return PointerEvent(places.mapIndexed { index, place ->
                val before = last.getOrNull(index)
                PointerInputChange(
                    id = PointerId(index + 1L),
                    uptimeMillis = step.at,
                    position = place,
                    pressed = step.pressed,
                    previousUptimeMillis = before?.uptimeMillis ?: step.at,
                    previousPosition = before?.position ?: place,
                    previousPressed = before?.pressed == true,
                    isInitiallyConsumed = step.consumed
                )
            })
        }
    }

    private class EditableDocument(text: FakeTextDocument) : ViewerDocument by text, ViewerMarkSource {
        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { PAGE_WIDTH }, FloatArray(pageCount) { PAGE_HEIGHT })

        override suspend fun pageMarks(page: Int, blank: Boolean) = ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) = Unit
    }

    private companion object {
        const val PAGE_WIDTH = 595f
        const val PAGE_HEIGHT = 842f
        const val VIEW_WIDTH = 1_080
        const val VIEW_HEIGHT = 2_000
        const val SPACING = 16.0
        const val LONG_PRESS = 400L
        const val SLOP = 16f
        const val KEYBOARD_TOP = 700
        const val WORDS = "one two three four five six seven"
        val LINES = (10..49).joinToString("\n") { "line $it" }
    }
}
