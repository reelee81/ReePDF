package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainFieldTypingTest {
    @Test
    fun aSingleChangeIsTakenAsTheKeyboardReportedIt() {
        assertChange(listOf(0, 1, 0, 2), change("1", "12", TextRange(0, 1) to TextRange(0, 2)))
        assertChange(listOf(5, 5, 5, 7), change("Label", "Label_1", TextRange(5, 5) to TextRange(5, 7)))
    }

    @Test
    fun aSelectionOnlyStepIsNoChange() {
        assertNull(MainTextChange.of("155", "155", emptyList()))
    }

    @Test
    fun severalChangesBecomeTheSmallestReplacementBetweenTheTwoTexts() {
        val twice = listOf(TextRange(0, 1) to TextRange(0, 1), TextRange(2, 3) to TextRange(2, 3))
        assertChange(listOf(0, 3, 0, 3), change("123", "x2y", *twice.toTypedArray()))
        assertChange(listOf(2, 2, 2, 3), change("11", "111", *twice.toTypedArray()))
        assertChange(listOf(1, 2, 1, 1), change("123", "13", *twice.toTypedArray()))
        assertChange(listOf(0, 0, 0, 2), change("", "05", *twice.toTypedArray()))
    }

    @Test
    fun theFieldCountsItsOwnPressesUntilEachEnds() {
        val press = MainFieldPress()
        val first = PressInteraction.Press(Offset.Zero)
        val second = PressInteraction.Press(Offset(1f, 1f))
        val states = mutableListOf(press.pressed)
        press.take(first)
        states += press.pressed
        press.take(second)
        press.take(PressInteraction.Release(first))
        states += press.pressed
        press.take(PressInteraction.Cancel(second))
        states += press.pressed
        assertEquals(listOf(false, true, true, false), states)
    }

    @Test
    fun theErrorBubbleStaysInsideTheColumnAndSixteenDpFromTheFreeWindow() {
        val free = IntRect(0, 91, 1080, 1536)
        assertBounds(IntRect(44, 91, 1036, 1536), MainErrorBubbleBounds.of(free, IntRect(44, 0, 1036, 0), 44f))
        assertBounds(IntRect(578, 91, 1940, 905), MainErrorBubbleBounds.of(IntRect(130, 91, 2340, 905), IntRect(578, 0, 1940, 0), 44f))
        assertBounds(IntRect(174, 91, 2296, 905), MainErrorBubbleBounds.of(IntRect(130, 91, 2340, 905), null, 44f))
        assertNull(MainErrorBubbleBounds.of(null, IntRect(44, 0, 1036, 0), 44f))
    }

    private fun change(original: String, current: String, vararg ranges: Pair<TextRange, TextRange>): MainTextChange? =
        MainTextChange.of(original, current, ranges.toList())

    private fun assertChange(expected: List<Int>, actual: MainTextChange?) =
        assertEquals(expected, actual?.let { listOf(it.originalStart, it.originalEnd, it.start, it.end) })

    private fun assertBounds(expected: IntRect, actual: IntRect?) = assertEquals(expected, actual)
}
