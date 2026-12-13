package hu.reelee81.reepdf.viewer

import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TextFieldInViewTest {
    @Test
    fun aCursorRequestWhileTypingGrowsToTheWholeFieldHeight() {
        assertRequest(Rect(100f, 0f, 102f, 123f), textFieldRequest(Rect(100f, 38f, 102f, 93f), fieldHeight = 123f))
    }

    @Test
    fun aRequestReachingBeyondTheFieldKeepsItsReach() {
        assertRequest(Rect(4f, -6f, 60f, 140f), textFieldRequest(Rect(4f, -6f, 60f, 140f), fieldHeight = 61f))
    }

    @Test
    fun theWholeFieldIsTheFocusRectWhenTheKeyboardComesUp() {
        val properties = FakeFocusProperties(Rect(100f, 38f, 102f, 93f))
        TextFieldInViewNode().applyFocusProperties(properties)
        assertSame(FocusProperties.UnsetFocusRect, properties.focusRect)
    }

    @Test
    fun everyRequestRevealsTheFieldOnceBeforeItIsPassedOn() {
        val calls = mutableListOf<String>()
        val node = PassedOn(calls, FakeReveal(calls))
        runBlocking { repeat(2) { node.bringIntoView(FakeCoordinates()) { Rect(100f, 38f, 102f, 93f) } } }
        assertEquals(listOf("reveal", "passed on", "reveal", "passed on"), calls)
    }

    @Test
    fun aFieldWithoutARevealOnlyPassesItsRequestsOn() {
        val calls = mutableListOf<String>()
        runBlocking { PassedOn(calls, null).bringIntoView(FakeCoordinates()) { null } }
        assertEquals(listOf("passed on"), calls)
    }

    private fun assertRequest(expected: Rect, actual: Rect) {
        assertEquals(expected, actual)
    }

    private class PassedOn(private val calls: MutableList<String>, reveal: TextFieldReveal?) : TextFieldInViewNode(reveal) {
        override suspend fun passOn(bounds: () -> Rect?) {
            calls += "passed on"
        }
    }

    private class FakeReveal(private val calls: MutableList<String>) : TextFieldReveal {
        override val pending = 0f

        override fun reveal() {
            calls += "reveal"
        }
    }

    private class FakeFocusProperties(override var focusRect: Rect) : FocusProperties {
        override var canFocus = true
    }
}
