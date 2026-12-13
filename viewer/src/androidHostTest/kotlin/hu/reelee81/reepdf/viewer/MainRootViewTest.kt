package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.unit.IntSize
import hu.reelee81.reepdf.core.MainField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainRootViewTest {
    private val viewport = FakeCoordinates()
    private val content = FakeCoordinates()
    private val root = MainRootView().also {
        it.viewport = viewport
        it.content = content
    }
    private val places = MainPanelPlaces()
    private var relayouts = 0
    private val inView = MainFieldsInView(root, places) { relayouts++ }

    @Test
    fun theSavedScrollIsTakenBeforeTheFirstLayout() {
        root.scrollTo(291)
        assertEquals(291, root.scrolled)
        root.scrollTo(0)
        assertEquals(0, root.scrolled)
        root.scrollTo(-5)
        assertEquals(0, root.scrolled)
    }

    @Test
    fun aSecondRequestBeforeTheNextLayoutScrollsNoFurther() {
        val field = FakeCoordinates(IntSize(300, 48), top = 350f)
        assertTrue(root.reveal(field))
        assertEquals(350, root.scrolled)
        assertFalse(root.reveal(field))
        assertEquals(350, root.scrolled)
    }

    @Test
    fun theScrollStillToBeLaidOutIsPending() {
        assertEquals(0f, root.pending)
        root.scrollTo(350)
        assertEquals(-350f, root.pending)
        content.top = -350f
        assertEquals(0f, root.pending)
        root.scrollTo(300)
        assertEquals(50f, root.pending)
    }

    @Test
    fun aFieldThatLeftTheScreenScrollsNothing() {
        val field = FakeCoordinates(IntSize(300, 48), top = 350f)
        field.isAttached = false
        assertFalse(root.reveal(field))
        assertFalse(root.reveal(null))
        field.isAttached = true
        content.isAttached = false
        assertFalse(root.reveal(field))
        assertEquals(0f, root.pending)
        assertEquals(0, root.scrolled)
    }

    @Test
    fun everyFieldButTheFileNameScrollsIntoView() {
        for (field in MainField.entries - MainField.NAME) assertNotNull("$field", inView.of(field))
        assertNull(inView.of(MainField.NAME))
    }

    @Test
    fun aRevealAsksForALayoutOnlyWhenItScrolled() {
        places.fieldPlaced(MainField.MARGIN, FakeCoordinates(IntSize(300, 48), top = 350f))
        val reveal = inView.of(MainField.MARGIN) ?: error("no reveal")
        reveal.reveal()
        assertEquals(1, relayouts)
        assertEquals(-350f, reveal.pending)
        reveal.reveal()
        assertEquals(1, relayouts)
    }

    @Test
    fun onlyAnotherSizeKeepsTheFocusedFieldInView() {
        places.fieldPlaced(MainField.ROWS, FakeCoordinates(IntSize(300, 48), top = 350f))
        inView.resized(IntSize(1080, 1500))
        assertEquals(0, root.scrolled)
        places.focusChanged(MainField.ROWS, true)
        inView.resized(IntSize(1080, 1500))
        assertEquals(0, root.scrolled)
        inView.resized(IntSize(2400, 600))
        assertEquals(350, root.scrolled)
    }

    @Test
    fun thePageGoesBackWhereTheOwnScrollFoundIt() {
        for (start in listOf(0, 120)) {
            root.scrollTo(start)
            val field = FakeCoordinates(IntSize(300, 48), top = 350f)
            places.fieldPlaced(MainField.MARGIN, field)
            places.focusChanged(MainField.MARGIN, true)
            repeat(3) {
                field.top = 350f
                inView.resized(LANDSCAPE)
                assertEquals(350, root.scrolled)
                field.top = start.toFloat()
                inView.resized(PORTRAIT)
                assertEquals(start, root.scrolled)
            }
        }
    }

    @Test
    fun theOwnScrollIsTakenBackAfterTheFieldIsLeftToo() {
        places.fieldPlaced(MainField.MARGIN, FakeCoordinates(IntSize(300, 48), top = 350f))
        places.focusChanged(MainField.MARGIN, true)
        inView.resized(LANDSCAPE)
        places.focusChanged(MainField.MARGIN, false)
        assertEquals(350, root.scrolled)
        relayouts = 0
        inView.resized(PORTRAIT)
        assertEquals(0, root.scrolled)
        assertEquals(1, relayouts)
    }

    @Test
    fun everyOwnScrollSinceTheUsersIsTakenBack() {
        root.scrollTo(40)
        assertTrue(root.reveal(FakeCoordinates(IntSize(300, 48), top = 200f)))
        assertTrue(root.reveal(FakeCoordinates(IntSize(300, 48), top = 350f)))
        assertEquals(350, root.scrolled)
        assertTrue(root.settle(null))
        assertEquals(40, root.scrolled)
        assertFalse(root.settle(null))
    }

    @Test
    fun theUsersScrollStaysAtAnotherSize() {
        places.fieldPlaced(MainField.MARGIN, FakeCoordinates(IntSize(300, 48), top = 350f))
        places.focusChanged(MainField.MARGIN, true)
        inView.resized(LANDSCAPE)
        places.focusChanged(MainField.MARGIN, false)
        root.scroll.dispatchRawDelta(70f)
        assertEquals(420, root.scrolled)
        relayouts = 0
        inView.resized(PORTRAIT)
        assertEquals(420, root.scrolled)
        assertEquals(0, relayouts)
    }

    @Test
    fun aRestoredScrollIsNotTakenBack() {
        assertTrue(root.reveal(FakeCoordinates(IntSize(300, 48), top = 350f)))
        root.scrollTo(350)
        assertFalse(root.settle(null))
        assertEquals(350, root.scrolled)
    }

    @Test
    fun theFocusedFileNameKeepsTheScrollAtAnotherSize() {
        places.fieldPlaced(MainField.NAME, FakeCoordinates(IntSize(300, 48), top = 350f))
        places.focusChanged(MainField.NAME, true)
        inView.resized(IntSize(2400, 600))
        assertEquals(0, root.scrolled)
    }

    @Test
    fun composesOwnScrollRestsWhileAFieldHasTheFocus() {
        var focused = false
        val spec = MainScrollSpec(object : BringIntoViewSpec {}) { focused }
        assertEquals(98f, spec.calculateScrollDistance(350f, 48f, 300f))
        focused = true
        assertEquals(0f, spec.calculateScrollDistance(350f, 48f, 300f))
    }

    @Test
    fun touchesReachTheScreenOnlyWhileTheGateIsOpen() {
        var closed = false
        val gate = MainTouchGateNode { closed }
        assertTrue(gate.sharePointerInputWithSiblings())
        closed = true
        assertFalse(gate.sharePointerInputWithSiblings())
    }

    private companion object {
        val PORTRAIT = IntSize(1080, 1500)
        val LANDSCAPE = IntSize(2400, 600)
    }
}
