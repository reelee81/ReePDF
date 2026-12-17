package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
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
import org.junit.Test

class ViewerFieldKeysTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aTabArrivingAloneIsTakenBackAndClosesLikeTheTabKey() {
        val tab = ViewerFieldTab()
        val closes = closes(tab)
        val field = TextFieldState("Label", TextRange(5))
        field.typed(tab) { insert(5, "\t") }
        field.typed(tab) { replace(0, 5, "\t") }
        assertEquals("Label 2", "${field.text} ${closes()}")
    }

    @Test
    fun aTabInsideLongerTextOrBesideAnotherChangeIsLeftToTheField() {
        val tab = ViewerFieldTab()
        val closes = closes(tab)
        val field = TextFieldState("Label", TextRange(5))
        field.typed(tab) { insert(5, "\tSheet") }
        field.typed(tab) {
            insert(0, "1")
            insert(6, "\t")
        }
        field.typed(tab) { insert(0, "2") }
        assertEquals("21Label\t\tSheet 0", "${field.text} ${closes()}")
    }

    @Test
    fun arrowsAndPageKeysAreTheFieldsButNeverLeaveIt() {
        for (key in STAYING_KEYS) {
            assertTrue(ViewerFieldKeys.stays(key))
            assertFalse(ViewerFieldKeys.leaves(key))
        }
    }

    @Test
    fun leavingKeysAreTakenBeforeTheField() {
        for (key in LEAVING_KEYS) {
            assertTrue(ViewerFieldKeys.leaves(key))
            assertFalse(ViewerFieldKeys.stays(key))
        }
    }

    @Test
    fun everyOtherKeyIsLeftToTheFieldAndTheScreen() {
        for (key in OTHER_KEYS) {
            assertFalse(ViewerFieldKeys.leaves(key))
            assertFalse(ViewerFieldKeys.stays(key))
        }
    }

    @Test
    fun onlyTheTwoEnterKeysSubmit() {
        for (key in STAYING_KEYS + LEAVING_KEYS + OTHER_KEYS) assertEquals(key == Key.Enter || key == Key.NumPadEnter, ViewerFieldKeys.submits(key))
    }

    @Test
    fun onlyTheVerticalArrowsAndThePageKeysStepByLineAndNeverWithAnotherModifierThanShift() {
        for ((key, step) in LINE_STEPS) {
            assertEquals(step, lineStep(key))
            assertNull(lineStep(key, ctrl = true))
            assertNull(lineStep(key, alt = true))
            assertNull(lineStep(key, meta = true))
        }
        for (key in STAYING_KEYS + LEAVING_KEYS + OTHER_KEYS + listOf(Key.NumPad2, Key.NumPad8, Key.NumPad9) - LINE_STEPS.keys) assertNull(lineStep(key))
    }

    @Test
    fun onlyTheShortcutsTheFieldCopiesWithAreCopies() {
        for (key in listOf(Key.C, Key.Insert, Key.NumPadInsert)) {
            assertTrue(copies(key, ctrl = true))
            assertFalse(copies(key, ctrl = false))
            assertFalse(copies(key, ctrl = true, shift = true))
            assertFalse(copies(key, ctrl = true, alt = true))
            assertFalse(copies(key, ctrl = true, meta = true))
        }
        assertTrue(copies(Key.Copy, ctrl = false))
        assertFalse(copies(Key.Copy, ctrl = true))
        assertFalse(copies(Key.Copy, ctrl = false, shift = true))
        for (key in listOf(Key.X, Key.V, Key.A, Key.Z)) assertFalse(copies(key, ctrl = true))
    }

    private fun closes(tab: ViewerFieldTab): () -> Int {
        var count = 0
        scope.launch { tab.follow { count++ } }
        return { count }
    }

    private fun TextFieldState.typed(tab: ViewerFieldTab, change: TextFieldBuffer.() -> Unit) {
        edit {
            change()
            with(tab) { transformInput() }
        }
        Snapshot.sendApplyNotifications()
    }

    private fun copies(key: Key, ctrl: Boolean, shift: Boolean = false, alt: Boolean = false, meta: Boolean = false): Boolean =
        ViewerFieldKeys.copies(key, ctrl = ctrl, shift = shift, alt = alt, meta = meta)

    private fun lineStep(key: Key, ctrl: Boolean = false, alt: Boolean = false, meta: Boolean = false): ViewerLineStep? =
        ViewerFieldKeys.lineStep(key, ctrl = ctrl, alt = alt, meta = meta)

    private companion object {
        val STAYING_KEYS = listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown)
        val LEAVING_KEYS = listOf(Key.Tab, Key.NavigateNext, Key.NavigatePrevious, Key.Escape)
        val LINE_STEPS = mapOf(
            Key.DirectionUp to ViewerLineStep.UP,
            Key.NumPadDirectionUp to ViewerLineStep.UP,
            Key.DirectionDown to ViewerLineStep.DOWN,
            Key.NumPadDirectionDown to ViewerLineStep.DOWN,
            Key.PageUp to ViewerLineStep.FIRST,
            Key.NumPadPageUp to ViewerLineStep.FIRST,
            Key.PageDown to ViewerLineStep.LAST,
            Key.NumPadPageDown to ViewerLineStep.LAST
        )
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
