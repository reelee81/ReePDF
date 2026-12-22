package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toOffset
import java.io.File
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private val fonts = ViewerTextFonts { File("src/androidMain/res/font/roboto_regular.ttf").readBytes() }
    private val reach = ViewerTouch(
        handleRadius = 24f,
        handleSlop = 24f,
        caretSide = HANDLE_SIDE,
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
    private val text = FakeTextDocument(3).apply {
        words = { _, _ -> uprightWord(ViewerTextPoint(100f, 305f), ViewerTextPoint(160f, 305f), floatArrayOf(100f, 300f, 160f, 310f)) }
        carets = { _, point -> ViewerTextPoint(point.x.roundToInt().toFloat(), 305f) }
    }
    private var focusAsked = 0
    private var windowHasFocus by mutableStateOf(true)
    private val opened = ArrayList<Offset>()
    private val hooks = EditHooks(askFocus = { focusAsked++ }, opened = { opened += it }, placed = { })

    @Before
    fun setUp() {
        state.open(ViewerWait.Reason.OPENING, 0) { EditableDocument(text) }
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
        val grab = ViewerHandleGrab(ViewerSelection.Handle.END, upright(anchor, ViewerSelection.Handle.END), 30f)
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
    fun theRightHandleOfASquareFollowsTheFingerAcrossAndNeverScrollsThePageDown() {
        placeSquare()
        state.scrollBy(0.0, frameOnScreen().top - (VIEW_HEIGHT - 60.0))
        val before = checkNotNull(editor.framed).box
        val start = frameOnScreen().topRight
        val (left, top) = scrolledAcross() to scrolled()
        touchFrame(
            start,
            move(50, Offset(VIEW_WIDTH - 10f, VIEW_HEIGHT - 10f)),
            check {
                frames(3)
                assertTrue(scrolledAcross() > left)
                assertEquals(top, scrolled(), 0.0)
            },
            lift(90)
        )
        val after = checkNotNull(editor.framed).box
        assertEquals(VIEW_WIDTH - 10f, frameOnScreen().right, 0.5f)
        assertEquals(listOf(before[0], before[1], before[3]), listOf(after[0], after[1], after[3]))
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun theBottomHandleOfASquareFollowsTheFingerDownAndNeverScrollsThePageAcross() {
        placeSquare()
        state.scrollBy(frameOnScreen().left - 60.0, frameOnScreen().bottom - (VIEW_HEIGHT - 200.0))
        val before = checkNotNull(editor.framed).box
        val start = frameOnScreen().bottomLeft
        val (left, top) = scrolledAcross() to scrolled()
        touchFrame(
            start,
            move(50, Offset(10f, VIEW_HEIGHT - 10f)),
            check {
                frames(3)
                assertTrue(scrolled() > top)
                assertEquals(left, scrolledAcross(), 0.0)
            },
            lift(90)
        )
        val after = checkNotNull(editor.framed).box
        assertEquals(VIEW_HEIGHT - 10f, frameOnScreen().bottom, 0.5f)
        assertEquals(listOf(before[0], before[1], before[2]), listOf(after[0], after[1], after[2]))
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun aSquareStaysAsItWasWhenTheSystemTakesTheFingerOrASecondOneComesDown() {
        placeSquare()
        val placed = checkNotNull(editor.framed).mark
        val start = frameOnScreen().topRight
        val stretch = move(50, start + Offset(200f, 0f))
        touchFrame(start, stretch, check { assertTrue(editor.movedFramed !== placed) }, taken(80))
        assertSame(placed, checkNotNull(editor.framed).mark)
        val two = Step.Fingers(80, listOf(start, start + Offset(300f, 300f)), pressed = true)
        assertEquals(ViewerDragEnd.GESTURE, touchFrame(start, stretch, two))
        assertSame(placed, checkNotNull(editor.framed).mark)
        assertNull(editor.movedFramed)
        assertEquals(1, editor.undoSteps)
    }

    @Test
    fun aTouchedSquareStaysDrawnUnderAStillFinger() {
        placeSquare()
        val placed = checkNotNull(editor.framed).mark
        touchFrame(frameOnScreen().center, check { assertEquals(listOf(placed), editor.shownMarks(0)) }, lift(400))
        assertSame(placed, checkNotNull(editor.framed).mark)
        assertEquals(listOf(placed), editor.shownMarks(0))
        assertEquals(1, editor.undoSteps)
    }

    private fun placeSquare() {
        editor.selectTool(ViewerEditTool.FORM_MARK)
        editor.chooseFormSymbol(ViewerFormSymbol.SQUARE)
        state.zoomBy(2f, 0.0, 0.0)
        state.scrollBy(400.0, 1_000.0)
        touchFrame(Offset(500f, 900f), lift(60))
    }

    private fun frameOnScreen(): Rect {
        val box = checkNotNull(editor.framed).box
        return checkNotNull(state.screenRect(0, Rect(box[0], box[1], box[2], box[3]))).inflate(reach.signatureMargin)
    }

    private fun scrolledAcross(): Double = checkNotNull(state.viewport).scrollX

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

    @Test
    fun aTapOnTheDropUnderTheCaretOpensTheMenuAndTheNextOneClosesIt() {
        val drop = dropAt(9)
        val caret = shown()
        for (shows in listOf(true, false, true)) {
            assertEquals(ViewerDragEnd.DONE, touch(drop, move(60, drop + Offset(5f, 9f)), move(LONG_PRESS + 100, drop), lift(LONG_PRESS + 200)))
            assertEquals(shows, open().touch)
            assertEquals(caret, shown())
            assertFalse(editor.holdsSelection)
        }
        touch(drop, taken(60))
        assertTrue(open().touch)
        assertEquals(0, focusAsked)

        touch(letter(5), lift(60))
        assertFalse(open().touch)
        assertTrue(editor.showsCaretHandle)
        assertEquals(1, focusAsked)
    }

    @Test
    fun onlyTheDropTakesTheCaretWithTheFingerTheCaretItselfMovesTheBox() {
        val drop = dropAt(9)
        val caret = shown()
        val box = boxOnScreen()
        val shift = bottom(2).x - bottom(open().cursor).x
        touch(
            drop,
            move(30, drop + Offset(SLOP - 1f, 0f)),
            check {
                assertEquals(caret, shown())
                assertFalse(editor.holdsSelection)
            },
            move(60, drop + Offset(shift, 0f)),
            check {
                assertTrue(editor.holdsCaret)
                assertEquals(TextRange(2), shown())
            },
            move(90, drop + Offset(shift, 300f)),
            lift(120)
        )
        assertEquals(TextRange(2), shown())
        assertFalse(editor.holdsSelection || open().touch)
        assertEquals(box, boxOnScreen())
        assertEquals(1, editor.undoSteps)

        val onCaret = bottom(2) - Offset(0f, 4f)
        touch(onCaret, move(50, onCaret + Offset(60f, 40f)), check { assertNull(state.handleAnchor(ViewerSelection.Handle.CARET)) }, lift(80))
        assertTrue(boxOnScreen().left > box.left && boxOnScreen().top > box.top)
        assertEquals(TextRange(2), shown())
        assertDropAt(2)
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun theDropCarriesTheCaretToTheOtherLinesToo() {
        box("one two three\nfour five six\nseven")
        touch(at(5), lift(60))
        val drop = bottom(open().cursor) + Offset(0f, 30f)
        val target = bottom(24) - bottom(open().cursor)
        touch(drop, move(40, drop + target), check { assertEquals(TextRange(24), shown()) }, move(80, drop + Offset(0f, 300f)), lift(120))
        assertTrue(open().cursor > 28)
    }

    @Test
    fun atTheEndOfTheTextTheDropIsTakenWhereItHangsAndTheCornerEverywhereElse() {
        box(WORDS)
        val end = bottom(WORDS.length)
        val onDrop = end + Offset(0f, 24f)
        val onCorner = end + Offset(8f, -12f)
        val box = boxOnScreen()
        fun assertResizes(start: Offset) {
            touch(
                start,
                move(50, start + Offset(80f, 80f)),
                check {
                    assertTrue(boxOnScreen().width > box.width)
                    assertFalse(editor.showsCaretHandle)
                },
                taken(80)
            )
            assertEquals(box, boxOnScreen())
        }
        assertResizes(onDrop)
        assertResizes(onCorner)

        touch(letter(WORDS.length - 1) + Offset(6f, 0f), lift(60))
        assertEquals(TextRange(WORDS.length), shown())
        assertTrue(editor.showsCaretHandle)
        assertResizes(onCorner)
        touch(onDrop, move(50, onDrop + bottom(4) - end), check { assertEquals(box, boxOnScreen()) }, lift(80))
        assertEquals(TextRange(4), shown())
        assertResizes(onDrop)
    }

    @Test
    fun underTheBoxTheDropTakesTheTapOnlyWhereItHangs() {
        val drop = dropAt(14)
        val under = bottom(14) + Offset(0f, HANDLE_SIDE - 2f)
        assertTrue(under.y > boxOnScreen().bottom + reach.signatureMargin + reach.signatureSlop)
        touch(under, lift(60))
        assertTrue(open().touch)
        val top = scrolled()
        touch(under, move(40, under - Offset(0f, 60f)), lift(80))
        assertEquals(top, scrolled(), 0.0)

        touch(drop + Offset(0f, HANDLE_SIDE), lift(60))
        assertNull(editor.typing)
    }

    @Test
    fun twoFingersPinchOverTheDropUnlessTheFirstOneAlreadyDragsTheCaret() {
        val drop = dropAt(9)
        val caret = shown()
        val aside = drop + Offset(200f, 0f)
        assertEquals(ViewerDragEnd.GESTURE, touch(drop, move(20, drop + Offset(4f, 0f)), Step.Fingers(30, listOf(drop, aside), pressed = true)))
        assertFalse(open().touch)
        assertEquals(caret, shown())

        val moved = drop + bottom(2) - bottom(open().cursor)
        assertEquals(ViewerDragEnd.DONE, touch(drop, move(30, moved), Step.Fingers(60, listOf(moved, aside), pressed = true), lift(90)))
        assertEquals(TextRange(2), shown())
    }

    @Test
    fun typingWhileTheFingerIsOnTheDropTakesTheDropAwayAndTheFingerDoesNothingMore() {
        val drop = dropAt(5)
        touch(drop, check { editor.typeText("Other", 5) }, lift(60))
        assertFalse(open().touch)

        touch(letter(1), lift(60))
        val next = bottom(open().cursor) + Offset(0f, 30f)
        touch(
            next,
            move(30, next + Offset(40f, 0f)),
            check {
                assertTrue(editor.holdsCaret)
                editor.typeText("Another", 7)
                assertFalse(editor.holdsSelection)
            },
            move(60, next - Offset(40f, 0f)),
            lift(90)
        )
        assertEquals(TextRange(7), shown())
        assertFalse(open().touch || editor.showsCaretHandle)
    }

    @Test
    fun aFingerRestingOnTheDropMovesNothingOnceTheDropIsGone() {
        scope.launch { editor.followWindow { windowHasFocus } }
        val changes = listOf(
            { focusWindow(false) },
            {
                focusWindow(false)
                focusWindow(true)
            },
            { editor.typeText("Other", 5) },
            { editor.moveCaret(WORDS.length, anchor = 0) }
        )
        for ((at, change) in changes.withIndex()) {
            for (inWindow in listOf(false, true)) {
                val drop = dropAt(9)
                val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(ViewerSelection.Handle.CARET) }
                var left: ViewerTypingDraft? = null
                run(
                    drop,
                    if (inWindow) {
                        takenInWindow(windowTouch(ViewerMotion()), ViewerSelection.Handle.CARET, position)
                    } else {
                        checkNotNull(textGrab(state, drop, reach, hooks, scope))
                    },
                    check {
                        change()
                        left = open()
                    },
                    move(60, drop + Offset(80f, 0f)),
                    check {
                        assertFalse("change $at", editor.holdsSelection)
                        assertNull(state.heldText())
                    },
                    lift(120),
                    window = { if (inWindow) position.corner().toOffset() else Offset.Zero }
                )
                assertSame("change $at", left, open())
                focusWindow(true)
                editor.commitTyping()
                editor.eraseAll()
            }
        }
    }

    @Test
    fun aCaretScrolledOutOfSightHasNoDropToTake() {
        val drop = dropAt(20)
        state.scrollBy(0.0, bottom(20).y - 6.0)
        assertDropAt(20)
        state.scrollBy(0.0, 12.0)
        assertNull(state.handleAnchor(ViewerSelection.Handle.CARET))
        touch(Offset(drop.x, 40f), lift(60))
        assertNull(editor.typing)
    }

    @Test
    fun theDropAtTheEdgeScrollsOnlyOnceItIsDragged() {
        box(LINES)
        state.setUncoveredHeight(KEYBOARD_TOP)
        val line = LINES.indexOf("line 40")
        editor.placeCaret(0, pagePoint(line + 1))
        state.scrollBy(0.0, bottom(line + 1).y - (KEYBOARD_TOP - 90.0))
        val start = bottom(open().cursor) + Offset(0f, 40f)
        assertTrue(start.y > KEYBOARD_TOP - reach.edge)
        val top = scrolled()
        touch(
            start,
            check {
                frames(60)
                assertEquals(top, scrolled(), 0.0)
            },
            move(30, start + Offset(0f, 30f)),
            check {
                frames(3)
                assertTrue(scrolled() > top)
                frames(2_000)
                assertEquals(KEYBOARD_TOP - reach.handleRadius * 2, boxOnScreen().bottom, 1f)
                assertTrue(open().cursor >= LINES.indexOf("line 49"))
                assertFalse(open().hasSelection)
            },
            lift(60)
        )
    }

    @Test
    fun theDropWorksInItsOwnWindowOverTheKeyboardAsOnThePage() {
        val drop = dropAt(9)
        val places = listOf(bottom(2), bottom(12), bottom(6)).map { drop + it - bottom(open().cursor) }
        val onPage = ArrayList<TextRange>()
        touch(drop, *places.flatMapIndexed { step, place -> listOf(move(30L * (step + 1), place), check { onPage += shown() }) }.toTypedArray(), lift(120))
        assertEquals(listOf(TextRange(2), TextRange(12), TextRange(6)), onPage)

        val back = dropAt(9)
        val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(ViewerSelection.Handle.CARET) }
        val inWindow = ArrayList<TextRange>()
        var window = position.corner().toOffset()
        val windows = windowTouch(ViewerMotion())
        run(
            back,
            takenInWindow(windows, ViewerSelection.Handle.CARET, position),
            *places.flatMapIndexed { step, place ->
                listOf(
                    move(30L * (step + 1), place),
                    check {
                        inWindow += shown()
                        assertEquals(ViewerSelection.Handle.CARET, windows.held)
                        window = position.corner().toOffset()
                    }
                )
            }.toTypedArray(),
            lift(120),
            window = { window }
        )
        assertEquals(onPage, inWindow)
        assertFalse(open().touch)

        val tapped = bottom(open().cursor) + Offset(0f, 30f)
        run(tapped, takenInWindow(windows, ViewerSelection.Handle.CARET, position), lift(60), window = { position.corner().toOffset() })
        assertTrue(open().touch)
        assertNull(windows.held)
    }

    @Test
    fun aHandleOverTheKeyboardIsDraggedInItsOwnWindowAsOnThePage() {
        for (kind in SELECTION_HANDLES) {
            box(WORDS)
            editor.selectAllTyped()
            val onStart = kind == ViewerSelection.Handle.START
            val anchor = checkNotNull(state.typedCaretLine(if (onStart) 0 else WORDS.length)).second
            val start = anchor + Offset(if (onStart) -24f else 24f, 30f)
            val places = listOf(letter(9), letter(5), letter(12)).map { Offset(start.x + it.x - anchor.x, start.y + 4f) }
            val onPage = ArrayList<TextRange>()
            touch(start, *places.flatMapIndexed { step, place -> listOf(move(30L * (step + 1), place), check { onPage += shown() }) }.toTypedArray(), lift(120))
            assertEquals(3, onPage.distinct().size)

            editor.selectAllTyped()
            val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(kind) }
            val inWindow = ArrayList<TextRange>()
            var window = position.corner().toOffset()
            val motion = ViewerMotion()
            val windows = windowTouch(motion)
            run(
                start,
                takenInWindow(windows, kind, position),
                *places.flatMapIndexed { step, place ->
                    listOf(
                        move(30L * (step + 1), place),
                        check {
                            inWindow += shown()
                            assertEquals(kind, windows.held)
                            assertTrue(motion.touching)
                            window = position.corner().toOffset()
                        }
                    )
                }.toTypedArray(),
                lift(120),
                window = { window }
            )
            assertEquals(onPage, inWindow)
            assertNull(windows.held)
            assertFalse(motion.touching)
            assertFalse(editor.holdsSelection)
            editor.commitTyping()
            editor.eraseAll()
        }
    }

    @Test
    fun theHandleOfThePageIsDraggedInItsOwnWindowToo() {
        editor.discard()
        state.selection.selectWord(0, ViewerTextPoint(120f, 305f), 3f)
        val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(ViewerSelection.Handle.END) }
        val windows = windowTouch(ViewerMotion())
        val start = screen(160f, 310f) + Offset(24f, 30f)
        run(
            start,
            takenInWindow(windows, ViewerSelection.Handle.END, position),
            check { assertEquals(ViewerSelection.Handle.END, state.selection.dragged) },
            move(30, start + (screen(220f, 310f) - screen(160f, 310f))),
            check { assertEquals(ViewerTextPoint(220f, 305f), state.selection.last?.point) },
            lift(60)
        )
        assertNull(state.selection.dragged)
        assertEquals(ViewerTextPoint(100f, 305f), state.selection.first?.point)
    }

    @Test
    fun whereTheWindowsOfTwoHandlesOverlapTheNearerOneIsDragged() {
        box("one two three\nfour five six")
        val onStart = overlapping(ViewerSelection.Handle.START) + Offset(-30f, 30f)
        val onEnd = overlapping(ViewerSelection.Handle.START) + Offset(-15f, 60f)
        assertEquals(TextRange(18, 7), draggedIn(ViewerSelection.Handle.END, onStart))
        assertEquals(TextRange(8, 17), draggedIn(ViewerSelection.Handle.START, onEnd))

        assertEquals(TextRange(18, 7), draggedIn(ViewerSelection.Handle.START, overlapping(ViewerSelection.Handle.START) + Offset(-75f, 75f)))
        assertEquals(TextRange(8, 17), draggedIn(ViewerSelection.Handle.END, overlapping(ViewerSelection.Handle.END) + Offset(75f, 75f)))
    }

    @Test
    fun aHandleUnderTheKeyboardDoesNotTakeTheFingerFromTheOneTheUserSees() {
        box("one two three\nfour five six")
        val start = overlapping(ViewerSelection.Handle.START)
        val onEnd = start + Offset(-15f, 60f)
        state.setUncoveredHeight(start.y.roundToInt() + 10)
        assertTrue(overlapping(ViewerSelection.Handle.END).y > state.uncoveredHeight)
        assertEquals(TextRange(18, 7), draggedIn(ViewerSelection.Handle.START, onEnd))
    }

    @Test
    fun aWindowTakesNoFingerWhileAnotherOneIsOnThePageOrSomethingCoversIt() {
        box(WORDS)
        editor.selectAllTyped()
        val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(ViewerSelection.Handle.END) }
        val start = position.corner().toOffset() + Offset(20f, 20f)
        val before = open()
        val motion = ViewerMotion()
        val windows = windowTouch(motion)
        motion.touching = true
        run(start, takenInWindow(windows, ViewerSelection.Handle.END, position))
        assertTrue(motion.touching)
        motion.touching = false
        editor.tapSwatch()
        run(start, takenInWindow(windows, ViewerSelection.Handle.END, position))
        assertNull(windows.held)
        assertFalse(motion.touching)
        assertSame(before, editor.typing)
    }

    @Test
    fun theFingerIsFollowedThroughAWindowThatMovesUnderIt() {
        val finger = HandleWindowFinger(Offset(100f, 200f))
        assertEquals(Offset(110f, 210f), finger.place(change(Offset(10f, 10f), Offset(10f, 10f))))
        assertEquals(Offset(110f, 210f), finger.place(change(Offset(10f, 10f), Offset(10f, 10f))))
        assertEquals(Offset(150f, 190f), finger.place(change(Offset(50f, -10f), Offset(10f, 10f))))
        assertEquals(Offset(160f, 195f), finger.place(change(Offset(20f, 15f), Offset(10f, 10f))))
        assertEquals(Offset(161f, 196f), finger.place(change(Offset(21f, 16f), Offset(20f, 15f))))
    }

    @Test
    fun aFingerOnThePageDoesNothingWhileAnotherHoldsAHandleInItsWindow() {
        val start = screen(200f, 400f)
        val top = scrolled()
        val motion = ViewerMotion()
        motion.touching = true
        var asked = 0
        fun swipe(blocked: Boolean) {
            val steps = listOf(move(0, start), move(30, start - Offset(0f, 90f)), move(60, start - Offset(0f, 180f)), lift(90))
            val input = ScriptedInput(ScriptedFingers(start, ArrayDeque(steps), { Offset.Zero }, touching = false))
            var end: Result<Unit>? = null
            suspend {
                input.surfaceGestures(state.surface, { blocked }, { asked++; null }, motion, ViewerFlingTrack()) {}
            }.startCoroutine(Continuation(EmptyCoroutineContext) { end = it })
            assertTrue(checkNotNull(end).exceptionOrNull() is NoMoreFingers)
        }
        swipe(blocked = true)
        assertEquals(0, asked)
        assertTrue(motion.touching)
        assertEquals(top, scrolled(), 0.0)
        swipe(blocked = false)
        assertEquals(1, asked)
        assertFalse(motion.touching)
        assertTrue(scrolled() > top)
    }

    @Test
    fun withoutTheFocusOfTheWindowNoHiddenHandleTakesTheFinger() {
        scope.launch { editor.followWindow { windowHasFocus } }
        val drop = dropAt(9)
        state.setUncoveredHeight(bottom(9).y.roundToInt() + 10)
        fun covered() = ViewerSelection.Handle.entries.filter { state.isHandleCovered(it, reach.handleRadius) }
        assertEquals(listOf(ViewerSelection.Handle.CARET), covered())
        focusWindow(false)
        assertTrue(covered().isEmpty())
        focusWindow(true)
        touch(drop, lift(60))
        assertNull(editor.typing)

        box("one two three")
        for (selection in listOf(TextRange(4, 7), TextRange(0, 13))) {
            val whole = selection.start == 0
            if (whole) editor.selectAllTyped() else touch(letter(5), held(), lift(LONG_PRESS + 50))
            assertEquals(selection, shown())
            assertEquals(SELECTION_HANDLES, covered().toSet())
            val box = boxOnScreen()
            val onHandle = bottom(selection.end) + Offset(24f, 40f)
            val target = onHandle + bottom(12) - bottom(selection.end)
            focusWindow(false)
            assertTrue(covered().isEmpty())
            if (whole) {
                touch(onHandle, move(30, target), check { assertTrue(editor.grabsCorner && boxOnScreen().width < box.width) }, taken(60))
            } else {
                assertEquals(ViewerDragEnd.PAN, touch(onHandle, move(30, target)))
            }
            assertEquals(selection, shown())
            assertEquals(box, boxOnScreen())
            focusWindow(true)
            touch(onHandle, move(30, target), lift(60))
            assertEquals(TextRange(selection.start, 12), shown())
        }
    }

    @Test
    fun theHandlesOfThePageFollowTheirTextInEveryDirectionAndTheOtherEndStays() {
        editor.discard()
        for (turned in TurnedText.all() + TurnedText.all(isBackwards = true)) {
            text.turned = turned
            state.selection.selectWord(0, turned.at(0f), 3f)
            assertEnds(turned, TurnedText.WORD_START, TurnedText.WORD_END)
            for ((kind, by, ends) in listOf(
                Triple(turned.aheadHandle, 30f, -30f to 70f),
                Triple(turned.behindHandle, -20f, -50f to 70f),
                Triple(turned.aheadHandle, -35f, -50f to 35f),
                Triple(turned.behindHandle, 60f, 10f to 35f),
                Triple(turned.behindHandle, 45f, 35f to 55f),
                Triple(turned.aheadHandle, 10f, 35f to 65f)
            )) {
                dragAlong(turned, kind, by)
                assertEnds(turned, ends.first, ends.second)
            }
            assertEquals("${turned.degrees}", 0f, turned.besideTheLine, 0.05f)
        }
    }

    @Test
    fun theHandlesOfATurnedBoxFollowItsTextToo() {
        for (degrees in TURNS) {
            turnedBox(WORDS, degrees)
            editor.selectText(0, pagePoint(5))
            editor.endSelecting()
            val box = boxOnScreen()
            val onEnd = center(ViewerSelection.Handle.END)
            val endLift = liftOf(ViewerSelection.Handle.END, 7)
            touch(
                onEnd,
                move(30, onEnd + bottom(12) - bottom(7)),
                check {
                    assertEquals(TextRange(4, 12), shown())
                    assertEquals("$degrees", endLift, heldLift(), 0.01f)
                },
                lift(60)
            )
            val onStart = center(ViewerSelection.Handle.START)
            val startLift = liftOf(ViewerSelection.Handle.START, 4)
            touch(onStart, move(30, onStart + bottom(1) - bottom(4)), check { assertEquals("$degrees", startLift, heldLift(), 0.01f) }, lift(60))
            assertEquals("$degrees", TextRange(12, 1), shown())
            assertEquals(box, boxOnScreen())
            assertEquals(0, editor.undoSteps)
        }
    }

    @Test
    fun theDropOfATurnedBoxIsTakenWhereItHangs() {
        for (degrees in TURNS) {
            turnedBox(WORDS, degrees)
            editor.placeCaret(0, pagePoint(9))
            val caret = open().cursor
            val drop = center(ViewerSelection.Handle.CARET)
            for (shows in listOf(true, false)) {
                touch(drop, lift(60))
                assertEquals("$degrees", shows, open().touch)
            }
            val raised = liftOf(ViewerSelection.Handle.CARET, caret)
            touch(
                drop,
                move(30, drop + bottom(2) - bottom(caret)),
                check {
                    assertTrue(editor.holdsCaret)
                    assertEquals("$degrees", raised, heldLift(), 0.01f)
                },
                lift(60)
            )
            assertEquals("$degrees", TextRange(2), shown())
        }
    }

    @Test
    fun onlyTheHandleOfATurnedBoxThatHangsDownReachesOverTheKeyboard() {
        val hanging = mapOf(90 to setOf(ViewerSelection.Handle.END), 180 to emptySet(), 270 to setOf(ViewerSelection.Handle.START))
        for ((degrees, kinds) in hanging) {
            for (kind in SELECTION_HANDLES) {
                turnedBox(WORDS, degrees)
                editor.selectText(0, pagePoint(5))
                editor.endSelecting()
                state.setUncoveredHeight(checkNotNull(state.handleAnchor(kind)).y.roundToInt() + 10)
                assertEquals("$degrees $kind", kind in kinds, state.isHandleCovered(kind, reach.handleRadius))
                if (kind !in kinds) continue

                val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(kind) }
                assertEquals(HANDLE_SIDE, position.extent(), 0f)
                val onHandle = center(kind)
                assertTrue(Rect(position.corner().toOffset(), Size(HANDLE_SIDE, HANDLE_SIDE)).contains(onHandle))
                val (from, to) = if (kind == ViewerSelection.Handle.END) 7 to 12 else 4 to 1
                run(
                    onHandle,
                    takenInWindow(windowTouch(ViewerMotion()), kind, position),
                    move(30, onHandle + bottom(to) - bottom(from)),
                    lift(60),
                    window = { position.corner().toOffset() }
                )
                assertEquals("$degrees", to, open().cursor)
            }
        }
        turnedBox(WORDS, 30)
        editor.placeCaret(0, pagePoint(5))
        assertEquals(110f, HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(ViewerSelection.Handle.CARET) }.extent(), 0f)
    }

    @Test
    fun aBoxUpsideDownScrollsUntilItsHandleAboveIsShownToo() {
        turnedBox(LINES, 180, ViewerTextPoint(300f, 830f))
        val line = LINES.indexOf("line 30")
        editor.selectText(0, pagePoint(line + 1))
        editor.endSelecting()
        state.scrollBy(0.0, center(ViewerSelection.Handle.END).y - 60.0)
        val onEnd = center(ViewerSelection.Handle.END)
        touch(
            onEnd,
            move(30, onEnd - Offset(0f, 40f)),
            check {
                frames(2_000)
                assertEquals(reach.handleRadius * 2, boxOnScreen().top, 1f)
            },
            lift(60)
        )
    }

    private fun turnedBox(words: String, degrees: Int, place: ViewerTextPoint = ViewerTextPoint(300f, 400f)) {
        val along = TurnedText(degrees).along
        val written = ViewerMarkText(words, 400, 12f, floatArrayOf(along.x, along.y, along.y, -along.x, place.x, place.y))
        val mark = ViewerSavedMark("turned", 1, ViewerMarkKind.TYPED, 0, 0f, ViewerMarkPath(ByteArray(0), FloatArray(0)), text = written)
        state.setUncoveredHeight(0)
        state.open(ViewerWait.Reason.OPENING, 0) { EditableDocument(text, ViewerPageMarks(listOf(mark), intArrayOf(1))) }
        state.startEditing()
        editor.selectTool(ViewerEditTool.TEXT)
        editor.tapText(0, written.point(3f, -7f), PAGE_WIDTH, PAGE_HEIGHT, 2f)
        assertEquals(words, open().mark.text?.text)
    }

    private fun center(kind: ViewerSelection.Handle): Offset = checkNotNull(state.handleCenter(kind, reach.handleRadius))

    private fun heldLift(): Float = checkNotNull(state.heldText()).lift * checkNotNull(state.viewport).zoom

    private fun liftOf(kind: ViewerSelection.Handle, index: Int): Float {
        val (top, bottom) = checkNotNull(state.typedCaretLine(index))
        return maxOf(0f, (top.y + bottom.y) / 2 - center(kind).y)
    }

    private fun dragAlong(turned: TurnedText, kind: ViewerSelection.Handle, by: Float) {
        val start = center(kind)
        assertEquals(kind, reach.nearestHandle(start, state::handlePlace))
        val target = start + Offset(turned.along.x, turned.along.y) * (by * checkNotNull(state.viewport).zoom)
        val grab = checkNotNull(ViewerSelectionHandles.grab(state, kind))
        val raised = maxOf(0f, grab.line().y - start.y)
        run(
            start,
            checkNotNull(windowGrab(state, kind, start, reach, scope) { it.position }),
            move(30, (start + target) / 2f),
            check { assertEquals("${turned.degrees} $kind", raised, heldLift(), 0.01f) },
            move(60, target),
            lift(90)
        )
    }

    private fun assertEnds(turned: TurnedText, start: Float, end: Float) {
        val handles = listOf(turned.behindHandle, turned.aheadHandle).map { checkNotNull(state.selection.handleOf(it)) }.map { ViewerTextPoint(it.x, it.y) }
        val anchors = listOf(state.selection.first, state.selection.last).map { checkNotNull(it?.point) }.sortedBy(turned::ahead)
        for (ends in listOf(handles, anchors)) {
            assertEquals("${turned.degrees}", start, turned.ahead(ends[0]), 0.01f)
            assertEquals("${turned.degrees}", end, turned.ahead(ends[1]), 0.01f)
        }
    }

    private fun focusWindow(focused: Boolean) {
        windowHasFocus = focused
        Snapshot.sendApplyNotifications()
    }

    private fun dropAt(index: Int): Offset {
        if (editor.typing == null) box(WORDS)
        touch(edge(index), lift(60))
        assertEquals(TextRange(index), shown())
        assertDropAt(index)
        focusAsked = 0
        return bottom(index) + Offset(0f, 30f)
    }

    private fun assertDropAt(index: Int) = assertEquals(bottom(index), checkNotNull(state.handleAnchor(ViewerSelection.Handle.CARET)))

    private fun bottom(index: Int): Offset = checkNotNull(state.typedCaretLine(index)).second

    private fun windowTouch(motion: ViewerMotion) = HandleWindowTouch(motion) { kind, position, place -> windowGrab(state, kind, position, reach, scope, place) }

    private fun overlapping(handle: ViewerSelection.Handle): Offset {
        editor.selectText(0, pagePoint(8))
        editor.endSelecting()
        val (top, bottom) = checkNotNull(state.typedCaretLine(18))
        editor.beginHandleDrag(ViewerSelection.Handle.END)
        editor.dragSelection(0, checkNotNull(state.pointOn(0, (top.x + bottom.x) / 2, (top.y + bottom.y) / 2)))
        editor.endSelecting()
        assertEquals(TextRange(8, 18), shown())
        return checkNotNull(state.handleAnchor(handle))
    }

    private fun draggedIn(window: ViewerSelection.Handle, finger: Offset): TextRange {
        overlapping(window)
        val position = HandleWindowPosition(HANDLE_SIDE) { state.handlePlace(window) }
        assertTrue(Rect(position.corner().toOffset(), Size(HANDLE_SIDE, HANDLE_SIDE)).contains(finger))
        val windows = windowTouch(ViewerMotion())
        run(
            finger,
            takenInWindow(windows, window, position),
            check { assertEquals(window, windows.held) },
            move(30, finger + Offset(checkNotNull(state.typedCaretLine(7)).second.x - checkNotNull(state.typedCaretLine(8)).second.x, 0f)),
            lift(60),
            window = { position.corner().toOffset() }
        )
        return shown()
    }

    private fun takenInWindow(windows: HandleWindowTouch, kind: ViewerSelection.Handle, position: HandleWindowPosition): ViewerDrag = { down ->
        with(windows) { take(kind, down, position.corner()) }
        ViewerDragEnd.DONE
    }

    private fun change(position: Offset, before: Offset) = PointerInputChange(
        id = PointerId(1),
        uptimeMillis = 0,
        position = position,
        pressed = true,
        previousUptimeMillis = 0,
        previousPosition = before,
        previousPressed = true,
        isInitiallyConsumed = false
    )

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

    private fun run(start: Offset, drag: ViewerDrag, vararg steps: Step, window: () -> Offset = { Offset.Zero }): ViewerDragEnd {
        val fingers = ScriptedFingers(start, ArrayDeque(steps.toList()), window)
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

    private class NoMoreFingers : AssertionError("The gesture waits for a finger that is already up")

    private class ScriptedInput(private val fingers: ScriptedFingers) : PointerInputScope {
        override val density = fingers.density
        override val fontScale = fingers.fontScale
        override val size = fingers.size
        override val viewConfiguration = fingers.viewConfiguration

        override suspend fun <R> awaitPointerEventScope(block: suspend AwaitPointerEventScope.() -> R): R = block(fingers)
    }

    private class ScriptedFingers(
        start: Offset,
        private val steps: ArrayDeque<Step>,
        private val window: () -> Offset,
        touching: Boolean = true
    ) : AwaitPointerEventScope {
        private var places = listOf(start)
        val down = PointerInputChange(
            id = PointerId(1),
            uptimeMillis = 0,
            position = start - window(),
            pressed = true,
            previousUptimeMillis = 0,
            previousPosition = start - window(),
            previousPressed = false,
            isInitiallyConsumed = false
        )
        val isDone: Boolean
            get() = steps.isEmpty()

        override val density = 2f
        override val fontScale = 1f
        override val size = IntSize(VIEW_WIDTH, VIEW_HEIGHT)
        override var currentEvent = PointerEvent(if (touching) listOf(down) else emptyList())
        override val viewConfiguration = object : ViewConfiguration {
            override val longPressTimeoutMillis = LONG_PRESS
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = SLOP
        }

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
            while (true) {
                when (val step = steps.removeFirstOrNull() ?: throw NoMoreFingers()) {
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
            val from = places
            places = step.places.ifEmpty { from.take(1) }
            val corner = window()
            return PointerEvent(places.mapIndexed { index, place ->
                val before = last.getOrNull(index)
                PointerInputChange(
                    id = PointerId(index + 1L),
                    uptimeMillis = step.at,
                    position = place - corner,
                    pressed = step.pressed,
                    previousUptimeMillis = before?.uptimeMillis ?: step.at,
                    previousPosition = (if (before == null) place else from[index]) - corner,
                    previousPressed = before?.pressed == true,
                    isInitiallyConsumed = step.consumed
                )
            })
        }
    }

    private class EditableDocument(text: FakeTextDocument, private val marks: ViewerPageMarks = ViewerPageMarks.NONE) : ViewerDocument by text, ViewerMarkSource {
        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { PAGE_WIDTH }, FloatArray(pageCount) { PAGE_HEIGHT })

        override suspend fun pageMarks(page: Int, blank: Boolean) = if (page == 0) marks else ViewerPageMarks.NONE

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
        const val HANDLE_SIDE = 80f
        val TURNS = listOf(90, 180, 270, 30)
        const val WORDS = "one two three four five six seven"
        val LINES = (10..49).joinToString("\n") { "line $it" }
    }
}
