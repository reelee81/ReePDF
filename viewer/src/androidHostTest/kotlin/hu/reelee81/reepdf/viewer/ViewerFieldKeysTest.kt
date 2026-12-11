package hu.reelee81.reepdf.viewer

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerFieldKeysTest {
    @Test
    fun arrowsAndPageKeysNeverLeaveAField() {
        for (closes in listOf(true, false)) {
            for (key in STAYING_KEYS) assertEquals(FieldKey.STAY, ViewerFieldKeys.of(key, closes))
        }
    }

    @Test
    fun focusMovingKeysCloseAFieldThroughItsOwnWay() {
        for (key in FOCUS_KEYS) assertEquals(FieldKey.CLOSE, ViewerFieldKeys.of(key, closes = true))
    }

    @Test
    fun focusMovingKeysStayInAFieldWithoutAClosingWay() {
        for (key in FOCUS_KEYS) assertEquals(FieldKey.STAY, ViewerFieldKeys.of(key, closes = false))
    }

    @Test
    fun everyOtherKeyIsLeftToTheFieldAndTheScreen() {
        for (closes in listOf(true, false)) {
            for (key in OTHER_KEYS) assertEquals(FieldKey.PASS, ViewerFieldKeys.of(key, closes))
        }
    }

    private companion object {
        val STAYING_KEYS = listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown)
        val FOCUS_KEYS = listOf(Key.Tab, Key.NavigateNext, Key.NavigatePrevious, Key.Escape)
        val OTHER_KEYS = listOf(
            Key.Back,
            Key.Enter,
            Key.NumPadEnter,
            Key.DirectionCenter,
            Key.MoveHome,
            Key.MoveEnd,
            Key.A,
            Key.Spacebar,
            Key.Backspace
        )
    }
}
