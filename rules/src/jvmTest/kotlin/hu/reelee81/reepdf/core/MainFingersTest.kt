package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainFingersTest {
    private val fingers = MainFingers()
    private var blocked = false
    private var asked = 0

    @Test
    fun theFirstFingerOwnsTheScreenFromItsDownToItsUp() {
        assertWhole(next(MainFingerAction.DOWN, 0, 1))
        assertTrue(fingers.isDown)
        assertEquals(0, fingers.owner)
        assertWhole(next(MainFingerAction.MOVE, 0, 1))
        assertWhole(next(MainFingerAction.UP, 0, 1), ends = true)
        assertFalse(fingers.isDown)
    }

    @Test
    fun aSecondFingerStaysOutForItsWholeLifeAndTheOwnersMovesGoOnAlone() {
        next(MainFingerAction.DOWN, 0, 1)
        assertNothing(next(MainFingerAction.POINTER_DOWN, 1, 2))
        assertOwner(MainFingerAction.MOVE, 0, next(MainFingerAction.MOVE, 1, 2), ends = false)
        assertNothing(next(MainFingerAction.POINTER_UP, 1, 2))
        assertWhole(next(MainFingerAction.MOVE, 0, 1))
        assertWhole(next(MainFingerAction.UP, 0, 1), ends = true)
    }

    @Test
    fun theOwnerThatLiftsFirstGoesOnAsAnUpAndTheOtherFingersStayOutToTheirEnd() {
        next(MainFingerAction.DOWN, 2, 1)
        next(MainFingerAction.POINTER_DOWN, 0, 2)
        next(MainFingerAction.POINTER_DOWN, 1, 3)
        assertOwner(MainFingerAction.UP, 2, next(MainFingerAction.POINTER_UP, 2, 3), ends = true)
        assertFalse(fingers.isDown)
        assertNothing(next(MainFingerAction.MOVE, 0, 2))
        assertNothing(next(MainFingerAction.POINTER_DOWN, 3, 3))
        assertNothing(next(MainFingerAction.POINTER_UP, 0, 3))
        assertNothing(next(MainFingerAction.MOVE, 1, 2))
        assertNothing(next(MainFingerAction.POINTER_UP, 3, 2))
        assertNothing(next(MainFingerAction.UP, 1, 1))
        assertWhole(next(MainFingerAction.DOWN, 1, 1))
        assertEquals(1, fingers.owner)
    }

    @Test
    fun aCancelGoesOnTogetherWithTheOwner() {
        next(MainFingerAction.DOWN, 0, 1)
        assertWhole(next(MainFingerAction.CANCEL, 0, 1), ends = true)
        next(MainFingerAction.DOWN, 0, 1)
        next(MainFingerAction.POINTER_DOWN, 1, 2)
        assertOwner(MainFingerAction.CANCEL, 0, next(MainFingerAction.CANCEL, 0, 2), ends = true)
        next(MainFingerAction.DOWN, 0, 1)
        next(MainFingerAction.POINTER_DOWN, 1, 2)
        next(MainFingerAction.POINTER_UP, 0, 2)
        assertNothing(next(MainFingerAction.CANCEL, 1, 1))
    }

    @Test
    fun aFirstFingerComingDownUnderALiftedPageOrItsDropStaysOutWhole() {
        blocked = true
        assertNothing(next(MainFingerAction.DOWN, 0, 1))
        assertFalse(fingers.isDown)
        blocked = false
        assertNothing(next(MainFingerAction.MOVE, 0, 1))
        assertNothing(next(MainFingerAction.POINTER_DOWN, 1, 2))
        assertNothing(next(MainFingerAction.MOVE, 0, 2))
        assertNothing(next(MainFingerAction.POINTER_UP, 0, 2))
        assertNothing(next(MainFingerAction.UP, 1, 1))
        assertWhole(next(MainFingerAction.DOWN, 3, 1))
        assertEquals(3, fingers.owner)
    }

    @Test
    fun theLiftedPageIsAskedOnlyWhenTheFirstFingerComesDown() {
        next(MainFingerAction.DOWN, 0, 1)
        next(MainFingerAction.POINTER_DOWN, 1, 2)
        next(MainFingerAction.MOVE, 0, 2)
        next(MainFingerAction.POINTER_UP, 1, 2)
        next(MainFingerAction.UP, 0, 1)
        assertEquals(1, asked)
        next(MainFingerAction.DOWN, 0, 1)
        assertEquals(2, asked)
    }

    @Test
    fun aNewFirstFingerEndsTheLastOwnerWhoseEndWasNeverSeenAndStartsOver() {
        next(MainFingerAction.DOWN, 0, 1)
        next(MainFingerAction.POINTER_DOWN, 1, 2)
        assertWhole(next(MainFingerAction.DOWN, 4, 1), ends = true)
        assertEquals(4, fingers.owner)
        assertNothing(next(MainFingerAction.UP, 5, 1), ends = true)
        assertFalse(fingers.isDown)
        next(MainFingerAction.DOWN, 0, 1)
        blocked = true
        assertNothing(next(MainFingerAction.DOWN, 1, 1), ends = true)
        assertFalse(fingers.isDown)
    }

    @Test
    fun otherEventsGoOnUnchanged() {
        assertWhole(next(MainFingerAction.OTHER, 0, 1))
        next(MainFingerAction.DOWN, 0, 1)
        assertWhole(next(MainFingerAction.OTHER, 0, 1))
        assertTrue(fingers.isDown)
    }

    private fun next(action: MainFingerAction, pointer: Int, pointers: Int): MainFingerStep =
        fingers.step(action, pointer, pointers) {
            asked++
            blocked
        }

    private fun assertNothing(step: MainFingerStep, ends: Boolean = false) {
        assertEquals(MainFingerPass.NOTHING, step.pass)
        assertEquals(ends, step.ends)
    }

    private fun assertWhole(step: MainFingerStep, ends: Boolean = false) {
        assertEquals(MainFingerPass.WHOLE, step.pass)
        assertEquals(ends, step.ends)
    }

    private fun assertOwner(action: MainFingerAction, pointer: Int, step: MainFingerStep, ends: Boolean) {
        assertEquals(MainFingerPass.OWNER, step.pass)
        assertEquals(action, step.action)
        assertEquals(pointer, step.pointer)
        assertEquals(ends, step.ends)
    }
}
