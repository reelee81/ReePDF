package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Offset
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerTypedSelectionTest {
    private val regular = ViewerTextFonts { File("src/androidMain/res/font/roboto_regular.ttf").readBytes() }.font(400)

    @Test
    fun aPressIsATapAMoveALongPressOrAPinch() {
        assertEquals(TypedPress.WAIT, press(elapsed = 50, distance = 2f, pressed = true, fingers = 1))
        assertEquals(TypedPress.MOVE, press(elapsed = 50, distance = 9f, pressed = true, fingers = 1))
        assertEquals(TypedPress.TAP, press(elapsed = 50, distance = 2f, pressed = false, fingers = 0))
        assertEquals(TypedPress.TAP, press(elapsed = 399, distance = 9f, pressed = false, fingers = 0))
        assertEquals(TypedPress.LONG, press(elapsed = 400, distance = 9f, pressed = true, fingers = 1))
        assertEquals(TypedPress.LONG, press(elapsed = 450, distance = 0f, pressed = false, fingers = 0))
        assertEquals(TypedPress.PINCH, press(elapsed = 50, distance = 0f, pressed = true, fingers = 2))
        assertEquals(TypedPress.PINCH, press(elapsed = 500, distance = 30f, pressed = true, fingers = 2))
        assertEquals(TypedPress.CANCEL, press(elapsed = 50, distance = 2f, pressed = false, fingers = 0, takenAway = true))
        assertEquals(TypedPress.CANCEL, press(elapsed = 450, distance = 2f, pressed = false, fingers = 0, takenAway = true))
    }

    @Test
    fun aLongPressSelectsTheWordWithoutThePunctuationAroundIt() {
        val text = ViewerMarkText.upright("Hello, (world)! 50% x--y\nnext", 400, 10f, 0f, 0f)

        assertEquals(0 to 5, word(text, 0, 1))
        assertEquals(8 to 13, word(text, 0, 9))
        assertEquals(16 to 19, word(text, 0, 17))
        assertEquals(20 to 24, word(text, 0, 21))
        assertEquals(25 to 29, word(text, 1, 1))
    }

    @Test
    fun aPressedPunctuationMarkAtAWordEdgeOrAmongMarksAloneIsSelectedAlone() {
        val text = ViewerMarkText.upright("Hello, (world)! a ... b", 400, 10f, 0f, 0f)

        assertEquals(5 to 6, word(text, 0, 5))
        assertEquals(13 to 14, word(text, 0, 13))
        assertEquals(7 to 8, word(text, 0, 7))
        assertEquals(19 to 20, word(text, 0, 19))
    }

    @Test
    fun aSpaceThePlaceAfterTheLineAndAnEmptyBoxHaveNoWord() {
        val text = ViewerMarkText.upright("Hello world", 400, 10f, 0f, 0f)
        val line = ViewerMarkText.LINE_HEIGHT * 10f
        val width = ViewerTypedLayout.lines(regular, text.text)[0].width * 10f

        assertNull(word(text, 0, 5))
        assertNull(ViewerTypedWords.wordAt(regular, text, ViewerTextPoint(width + 1f, line / 2)))
        assertNull(ViewerTypedWords.wordAt(regular, text, ViewerTextPoint(-1f, line / 2)))
        assertNull(ViewerTypedWords.wordAt(regular, ViewerMarkText.upright("", 400, 10f, 0f, 0f), ViewerTextPoint(2f, line / 2)))
    }

    @Test
    fun aTurnedTextFindsItsWordAlongItsOwnLine() {
        val turned = ViewerMarkText("ab cd", 400, 10f, floatArrayOf(0f, 1f, -1f, 0f, 100f, 100f))
        val offsets = ViewerTypedLayout.lines(regular, turned.text)[0].offsets
        val along = (offsets[3] + offsets[4]) / 2 * 10f
        val across = ViewerMarkText.LINE_HEIGHT * 10f / 2

        assertEquals(3 to 5, ViewerTypedWords.wordAt(regular, turned, turned.point(along, -across)))
    }

    @Test
    fun aDragAfterALongPressMovesTheEndOnTheFingersSide() {
        assertSpan(7 to 1, ViewerTypedWords.extended(3, 7, 1))
        assertSpan(3 to 9, ViewerTypedWords.extended(3, 7, 9))
        assertSpan(3 to 7, ViewerTypedWords.extended(3, 7, 5))
        assertSpan(3 to 7, ViewerTypedWords.extended(3, 7, 3))
        assertSpan(4 to 2, ViewerTypedWords.extended(4, 4, 2))
        assertSpan(4 to 6, ViewerTypedWords.extended(4, 4, 6))
        assertSpan(4 to 4, ViewerTypedWords.extended(4, 4, 4))
    }

    @Test
    fun theNearestHandleWithinReachIsGrabbed() {
        val start = Offset(100f, 100f)
        val end = Offset(200f, 100f)

        assertEquals(ViewerSelection.Handle.START, nearest(Offset(90f, 110f), start, end))
        assertEquals(ViewerSelection.Handle.END, nearest(Offset(210f, 110f), start, end))
        assertEquals(ViewerSelection.Handle.START, nearest(Offset(105f, 110f), start, end))
        assertNull(nearest(Offset(150f, 110f), start, end))
        assertEquals(ViewerSelection.Handle.END, nearest(Offset(105f, 110f), null, Offset(110f, 100f)))
        assertEquals(ViewerSelection.Handle.START, nearest(Offset(100f, 110f), start, start))
        assertNull(nearest(Offset(100f, 110f), null, null))
    }

    @Test
    fun theDropUnderTheCaretIsGrabbedOnlyBelowTheLineOfTheCaret() {
        val caret = Offset(100f, 100f)
        for (under in listOf(Offset(100f, 100f), Offset(85f, 130f), Offset(115f, 130f), Offset(100f, 115f))) {
            assertEquals(ViewerSelection.Handle.CARET, nearest(under, null, null, caret))
        }
        for (beside in listOf(Offset(100f, 99f), Offset(84f, 115f), Offset(116f, 115f), Offset(100f, 131f))) assertNull(nearest(beside, null, null, caret))
    }

    private fun assertSpan(expected: Pair<Int, Int>, actual: Pair<Int, Int>) = assertEquals(expected, actual)

    private fun press(elapsed: Long, distance: Float, pressed: Boolean, fingers: Int, takenAway: Boolean = false): TypedPress =
        ViewerTypedPress.of(elapsed, longPress = 400, distance = distance, slop = 8f, pressed = pressed, fingers = fingers, takenAway = takenAway)

    private fun word(text: ViewerMarkText, row: Int, index: Int): Pair<Int, Int>? {
        val offsets = ViewerTypedLayout.lines(regular, text.text)[row].offsets
        val x = (offsets[index] + offsets[index + 1]) / 2 * text.size
        val y = (row + 0.5f) * ViewerMarkText.LINE_HEIGHT * text.size
        return ViewerTypedWords.wordAt(regular, text, ViewerTextPoint(x, y))
    }

    private fun nearest(position: Offset, start: Offset?, end: Offset?, caret: Offset? = null): ViewerSelection.Handle? =
        ViewerSelectionHandles.nearest(position, radius = 10f, slop = 10f, caretSide = 30f) { kind ->
            when (kind) {
                ViewerSelection.Handle.START -> start
                ViewerSelection.Handle.END -> end
                ViewerSelection.Handle.CARET -> caret
            }?.let { upright(it, kind) }
        }
}
